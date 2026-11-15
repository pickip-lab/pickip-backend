package com.pickip.webhook.retry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;

/** Bounded, in-memory handoff from a platform receiver to the durable reaction inbox. */
public final class ReactionIngressRetryQueue<T> implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(ReactionIngressRetryQueue.class);

    public record Policy(int capacity, Duration initialDelay, Duration maxDelay) {
        public Policy {
            if (capacity < 1 || initialDelay == null || maxDelay == null
                    || initialDelay.isZero() || initialDelay.isNegative()
                    || maxDelay.compareTo(initialDelay) < 0) {
                throw new IllegalArgumentException("Reaction 수신 재시도 설정이 올바르지 않습니다.");
            }
        }
    }

    private final String platform;
    private final Function<T, String> eventId;
    private final Consumer<T> persist;
    private final Policy policy;
    private final ConcurrentHashMap<String, T> pending = new ConcurrentHashMap<>();
    private final Semaphore capacity;
    private final ScheduledThreadPoolExecutor executor;
    private final AtomicLong recovered = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private volatile boolean closed;

    public ReactionIngressRetryQueue(String platform, String workerName, Function<T, String> eventId,
                                     Consumer<T> persist, Policy policy) {
        this.platform = Objects.requireNonNull(platform);
        this.eventId = Objects.requireNonNull(eventId);
        this.persist = Objects.requireNonNull(persist);
        this.policy = Objects.requireNonNull(policy);
        this.capacity = new Semaphore(policy.capacity());
        this.executor = new ScheduledThreadPoolExecutor(2, task -> {
            Thread worker = new Thread(task, workerName);
            worker.setDaemon(true);
            return worker;
        });
        executor.setRemoveOnCancelPolicy(true);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    public synchronized void submit(T event) {
        String key = Objects.requireNonNull(eventId.apply(event));
        if (closed) {
            dropped.incrementAndGet();
            log.error("{} 수신 대기열이 종료되었습니다. eventId={}", platform, key);
            return;
        }
        if (pending.putIfAbsent(key, event) != null) return;
        if (!capacity.tryAcquire()) {
            pending.remove(key, event);
            dropped.incrementAndGet();
            log.error("{} 수신 대기열이 가득 찼습니다. eventId={}", platform, key);
            return;
        }
        schedule(key, event, 0);
    }

    private void schedule(String key, T event, int failures) {
        long initial = Math.max(1, policy.initialDelay().toMillis());
        long maximum = Math.max(initial, policy.maxDelay().toMillis());
        long factor = 1L << Math.min(Math.max(failures - 1, 0), 20);
        long delay = failures == 0 ? 0
                : initial > maximum / factor ? maximum : Math.min(maximum, initial * factor);
        try {
            executor.schedule(() -> attempt(key, event, failures), delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException exception) {
            release(key, event);
            dropped.incrementAndGet();
            log.error("{} 수신 재시도를 예약하지 못했습니다. eventId={}", platform, key, exception);
        }
    }

    private void attempt(String key, T event, int failures) {
        try {
            persist.accept(event);
            if (failures > 0) recovered.incrementAndGet();
            release(key, event);
        } catch (RuntimeException exception) {
            if (failures == 0) {
                log.warn("{} Reaction 저장 실패. 재시도합니다. eventId={}", platform, key, exception);
            } else {
                log.warn("{} Reaction 저장 재시도 실패. eventId={}, attempts={}, cause={}",
                        platform, key, failures + 1, exception.toString());
            }
            schedule(key, event, failures + 1);
        }
    }

    private synchronized void release(String key, T event) {
        if (pending.remove(key, event)) capacity.release();
    }

    public int pendingCount() { return pending.size(); }
    public int capacity() { return policy.capacity(); }
    public long recoveredCount() { return recovered.get(); }
    public long droppedCount() { return dropped.get(); }

    @Override
    public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            executor.shutdown();
        }
        try {
            if (!executor.awaitTermination(2, TimeUnit.SECONDS)) executor.shutdownNow();
        } catch (InterruptedException exception) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        int remaining = pending.size();
        if (remaining > 0) {
            dropped.addAndGet(remaining);
            log.error("{} 수신 대기열 종료 시 미처리 이벤트가 유실되었습니다. count={}", platform, remaining);
        }
    }
}
