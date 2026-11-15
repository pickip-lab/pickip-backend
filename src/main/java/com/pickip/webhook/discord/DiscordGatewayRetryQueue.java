package com.pickip.webhook.discord;

import com.pickip.platform.config.DiscordGatewayRetryProperties;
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
public class DiscordGatewayRetryQueue {
    private static final Logger log = LoggerFactory.getLogger(DiscordGatewayRetryQueue.class);
    private final DiscordReactionGatewayHandler handler;
    private final DiscordGatewayRetryProperties properties;
    private final ConcurrentHashMap<String, DiscordGatewayReaction> pending = new ConcurrentHashMap<>();
    private final Semaphore capacity;
    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(2, task -> {
        Thread worker = new Thread(task, "discord-gateway-retry");
        worker.setDaemon(true);
        return worker;
    });
    private final AtomicLong recovered = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();

    public DiscordGatewayRetryQueue(DiscordReactionGatewayHandler handler,
                                    DiscordGatewayRetryProperties properties) {
        if (properties.initialDelay().isZero() || properties.initialDelay().isNegative()
                || properties.maxDelay().compareTo(properties.initialDelay()) < 0) {
            throw new IllegalArgumentException("Discord Gateway 재시도 간격 설정이 올바르지 않습니다.");
        }
        this.handler = handler;
        this.properties = properties;
        this.capacity = new Semaphore(properties.capacity());
        executor.setRemoveOnCancelPolicy(true);
    }

    void submit(DiscordGatewayReaction reaction) {
        if (pending.putIfAbsent(reaction.eventId(), reaction) != null) return;
        if (!capacity.tryAcquire()) {
            pending.remove(reaction.eventId(), reaction);
            dropped.incrementAndGet();
            log.error("Discord Gateway 수신 대기열이 가득 찼습니다. eventId={}", reaction.eventId());
            return;
        }
        schedule(reaction, 0);
    }

    private void schedule(DiscordGatewayReaction reaction, int failures) {
        long initial = Math.max(1, properties.initialDelay().toMillis());
        long maximum = Math.max(initial, properties.maxDelay().toMillis());
        long factor = 1L << Math.min(Math.max(failures - 1, 0), 20);
        long delay = failures == 0 ? 0
                : initial > maximum / factor ? maximum : Math.min(maximum, initial * factor);
        try {
            executor.schedule(() -> attempt(reaction, failures), delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException rejected) {
            release(reaction);
            dropped.incrementAndGet();
            log.error("Discord Gateway 재시도를 예약하지 못했습니다. eventId={}", reaction.eventId(), rejected);
        }
    }

    private void attempt(DiscordGatewayReaction reaction, int failures) {
        try {
            handler.accept(reaction);
            if (failures > 0) recovered.incrementAndGet();
            release(reaction);
        } catch (RuntimeException failure) {
            if (failures == 0) {
                log.warn("Discord Reaction DB 저장 실패. 재시도합니다. eventId={}", reaction.eventId(), failure);
            } else {
                log.warn("Discord Reaction DB 재시도 실패. eventId={}, attempts={}, cause={}",
                        reaction.eventId(), failures + 1, failure.toString());
            }
            schedule(reaction, failures + 1);
        }
    }

    private void release(DiscordGatewayReaction reaction) {
        if (pending.remove(reaction.eventId(), reaction)) capacity.release();
    }

    public int pendingCount() { return pending.size(); }
    public int capacity() { return properties.capacity(); }
    public long recoveredCount() { return recovered.get(); }
    public long droppedCount() { return dropped.get(); }

    @PreDestroy
    public void stop() {
        executor.shutdownNow();
        if (!pending.isEmpty()) {
            log.warn("Discord Gateway 종료 시 재시도 대기 이벤트가 남아 있습니다. count={}", pending.size());
        }
    }
}
