package com.pickip.webhook.discord;

import com.pickip.platform.config.DiscordGatewayRetryProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

class DiscordGatewayRetryQueueTests {
    private DiscordGatewayRetryQueue queue;
    private final DiscordReactionGatewayHandler handler = mock(DiscordReactionGatewayHandler.class);

    @AfterEach
    void stop() {
        if (queue != null) queue.stop();
    }

    @Test
    void retriesFailedDatabaseWriteWithSameEventAndReleasesCapacity() throws InterruptedException {
        queue = new DiscordGatewayRetryQueue(handler,
                new DiscordGatewayRetryProperties(1, Duration.ofMillis(20), Duration.ofMillis(100)));
        CountDownLatch recovered = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        doAnswer(invocation -> {
            if (attempts.getAndIncrement() < 2) throw new IllegalStateException("DB unavailable");
            recovered.countDown();
            return null;
        }).when(handler).accept(any(DiscordGatewayReaction.class));
        DiscordGatewayReaction reaction = reaction(10);

        queue.submit(reaction);

        assertThat(recovered.await(2, TimeUnit.SECONDS)).isTrue();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        while (queue.pendingCount() != 0 && System.nanoTime() < deadline) Thread.sleep(5);
        assertThat(queue.pendingCount()).isZero();
        assertThat(queue.recoveredCount()).isEqualTo(1);
        assertThat(queue.droppedCount()).isZero();
        verify(handler, times(3)).accept(reaction);
    }

    @Test
    void boundsBacklogAndSkipsDuplicateEventWhileRetryIsPending() {
        queue = new DiscordGatewayRetryQueue(handler,
                new DiscordGatewayRetryProperties(1, Duration.ofHours(1), Duration.ofHours(1)));
        doThrow(new IllegalStateException("DB unavailable"))
                .when(handler).accept(any(DiscordGatewayReaction.class));
        DiscordGatewayReaction first = reaction(10);
        DiscordGatewayReaction second = reaction(11);

        queue.submit(first);
        queue.submit(first);
        queue.submit(second);

        assertThat(queue.pendingCount()).isEqualTo(1);
        assertThat(queue.droppedCount()).isEqualTo(1);
        verify(handler, timeout(500)).accept(first);
        verify(handler, times(0)).accept(second);
    }

    @Test
    void acceptsGatewayEventWithoutWaitingForDatabaseWrite() throws InterruptedException {
        queue = new DiscordGatewayRetryQueue(handler,
                new DiscordGatewayRetryProperties(1, Duration.ofMillis(20), Duration.ofMillis(100)));
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        doAnswer(invocation -> {
            writing.countDown();
            releaseWrite.await(2, TimeUnit.SECONDS);
            return null;
        }).when(handler).accept(any(DiscordGatewayReaction.class));

        queue.submit(reaction(10));

        assertThat(writing.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(queue.pendingCount()).isEqualTo(1);
        releaseWrite.countDown();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        while (queue.pendingCount() != 0 && System.nanoTime() < deadline) Thread.sleep(5);
        assertThat(queue.pendingCount()).isZero();
    }

    private DiscordGatewayReaction reaction(long sequence) {
        return new DiscordGatewayReaction("session", sequence, "100", "200", "300", "400", "✅", null);
    }
}
