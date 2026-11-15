package com.pickip.webhook.mattermost;

import com.pickip.platform.config.MattermostCaptureProperties;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionEvent;
import com.pickip.reaction.service.ReactionEventService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class MattermostReactionRetryQueueTests {
    private final ReactionEventService service = mock(ReactionEventService.class);
    private MattermostReactionRetryQueue queue;

    @AfterEach
    void stop() {
        if (queue != null) queue.stop();
    }

    @Test
    void retriesSameReactionAfterDatabaseFailureWithoutEnqueuingDuplicate() throws InterruptedException {
        queue = new MattermostReactionRetryQueue(service,
                new MattermostCaptureProperties(false, 1, Duration.ofMillis(20), Duration.ofMillis(100)));
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFailure = new CountDownLatch(1);
        CountDownLatch saved = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        ReactionEvent reaction = new ReactionEvent(PlatformProvider.MATTERMOST, "reaction:123",
                "http://localhost:8065", "aaaaaaaaaaaaaaaaaaaaaaaaaa", "white_check_mark",
                "cccccccccccccccccccccccccc", "bbbbbbbbbbbbbbbbbbbbbbbbbb", true);
        doAnswer(invocation -> {
            if (attempts.getAndIncrement() == 0) {
                firstStarted.countDown();
                releaseFailure.await(2, TimeUnit.SECONDS);
                throw new IllegalStateException("DB unavailable");
            }
            saved.countDown();
            return null;
        }).when(service).accept(reaction);

        queue.submit(reaction);
        assertThat(firstStarted.await(1, TimeUnit.SECONDS)).isTrue();
        queue.submit(reaction);
        releaseFailure.countDown();

        assertThat(saved.await(2, TimeUnit.SECONDS)).isTrue();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        while (queue.pendingCount() != 0 && System.nanoTime() < deadline) Thread.sleep(5);
        assertThat(queue.pendingCount()).isZero();
        assertThat(queue.recoveredCount()).isEqualTo(1);
        assertThat(queue.droppedCount()).isZero();
        verify(service, times(2)).accept(reaction);
    }
}
