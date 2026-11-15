package com.pickip.webhook.mattermost;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MattermostWebSocketHealthIndicatorTests {
    private final MattermostWebSocketLifecycle lifecycle = mock(MattermostWebSocketLifecycle.class);
    private final MattermostReactionRetryQueue queue = mock(MattermostReactionRetryQueue.class);
    private final MattermostReactionMapper mapper = mock(MattermostReactionMapper.class);
    private final MattermostWebSocketHealthIndicator health =
            new MattermostWebSocketHealthIndicator(lifecycle, queue, mapper);

    @Test
    void reportsMalformedReactionAsUnhealthy() {
        when(lifecycle.status()).thenReturn("CONNECTED");
        when(queue.capacity()).thenReturn(10);
        when(mapper.invalidEventCount()).thenReturn(1L);

        assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.health().getDetails()).containsEntry("invalidEvents", 1L);
    }
}
