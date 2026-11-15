package com.pickip.webhook.mattermost;

import com.pickip.platform.config.MattermostCaptureProperties;
import com.pickip.reaction.domain.ReactionEvent;
import com.pickip.reaction.service.ReactionEventService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class MattermostReactionRetryQueue {
    private static final Logger log = LoggerFactory.getLogger(MattermostReactionRetryQueue.class);
    private final ReactionEventService service;
    private final MattermostCaptureProperties properties;
    private final ConcurrentHashMap<String, ReactionEvent> pending = new ConcurrentHashMap<>();
    private final Semaphore capacity;
    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(2, task -> {
        Thread worker = new Thread(task, "mattermost-reaction-retry");
        worker.setDaemon(true);
        return worker;
    });
    private final AtomicLong recovered = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();

    public MattermostReactionRetryQueue(ReactionEventService service, MattermostCaptureProperties properties) {
        if (properties.retryInitialDelay() == null || properties.retryMaxDelay() == null
                || properties.retryInitialDelay().isNegative() || properties.retryInitialDelay().isZero()
                || properties.retryMaxDelay().compareTo(properties.retryInitialDelay()) < 0) {
            throw new IllegalArgumentException("Mattermost Reaction 재시도 간격 설정이 올바르지 않습니다.");
        }
        this.service = service;
        this.properties = properties;
        this.capacity = new Semaphore(properties.retryCapacity());
        executor.setRemoveOnCancelPolicy(true);
    }

    public void submit(ReactionEvent reaction) {
        if (pending.putIfAbsent(reaction.externalEventId(), reaction) != null) return;
        if (!capacity.tryAcquire()) {
            pending.remove(reaction.externalEventId(), reaction);
            dropped.incrementAndGet();
            log.error("Mattermost Reaction 대기열이 가득 찼습니다. eventId={}", reaction.externalEventId());
            return;
        }
        schedule(reaction, 0);
    }

    private void schedule(ReactionEvent reaction, int failures) {
        long initial = Math.max(1, properties.retryInitialDelay().toMillis());
        long maximum = Math.max(initial, properties.retryMaxDelay().toMillis());
        long factor = 1L << Math.min(Math.max(failures - 1, 0), 20);
        long delay = failures == 0 ? 0
                : initial > maximum / factor ? maximum : Math.min(maximum, initial * factor);
        try {
            executor.schedule(() -> attempt(reaction, failures), delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException exception) {
            release(reaction);
            dropped.incrementAndGet();
            log.error("Mattermost Reaction 재시도 예약 실패. eventId={}", reaction.externalEventId(), exception);
        }
    }

    private void attempt(ReactionEvent reaction, int failures) {
        try {
            service.accept(reaction);
            if (failures > 0) recovered.incrementAndGet();
            release(reaction);
        } catch (RuntimeException exception) {
            if (failures == 0) {
                log.warn("Mattermost Reaction 저장 실패. 재시도합니다. eventId={}", reaction.externalEventId(), exception);
            } else {
                log.warn("Mattermost Reaction 저장 재시도 실패. eventId={}, attempts={}, cause={}",
                        reaction.externalEventId(), failures + 1, exception.toString());
            }
            schedule(reaction, failures + 1);
        }
    }

    private void release(ReactionEvent reaction) {
        if (pending.remove(reaction.externalEventId(), reaction)) capacity.release();
    }

    public int pendingCount() { return pending.size(); }
    public int capacity() { return properties.retryCapacity(); }
    public long recoveredCount() { return recovered.get(); }
    public long droppedCount() { return dropped.get(); }

    @PreDestroy
    public void stop() {
        executor.shutdownNow();
        if (!pending.isEmpty()) log.warn("Mattermost Reaction 종료 시 대기 이벤트가 남았습니다. count={}", pending.size());
    }
}
