package com.pickip.webhook.discord;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DiscordGatewayHealthIndicatorTests {
    private final DiscordGatewayLifecycle lifecycle = mock(DiscordGatewayLifecycle.class);
    private final DiscordGatewayRetryQueue retries = mock(DiscordGatewayRetryQueue.class);
    private final DiscordGatewayHealthIndicator health = new DiscordGatewayHealthIndicator(lifecycle, retries);

    @Test
    void reportsConnectedGatewayAndAvailableRetryCapacityAsHealthy() {
        when(lifecycle.status()).thenReturn("CONNECTED");
        when(retries.pendingCount()).thenReturn(3);
        when(retries.capacity()).thenReturn(10);

        var result = health.health();

        assertThat(result.getStatus()).isEqualTo(Status.UP);
        assertThat(result.getDetails()).containsEntry("retryPending", 3).containsEntry("gateway", "CONNECTED");
    }

    @Test
    void reportsDisconnectOrFullRetryQueueAsUnhealthy() {
        when(lifecycle.status()).thenReturn("DISCONNECTED", "CONNECTED");
        when(retries.pendingCount()).thenReturn(10);
        when(retries.capacity()).thenReturn(10);

        assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void disabledGatewayDoesNotMakeAppUnhealthy() {
        when(lifecycle.status()).thenReturn("DISABLED");

        assertThat(health.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void remainsUnhealthyAfterAnEventWasDropped() {
        when(lifecycle.status()).thenReturn("CONNECTED");
        when(retries.capacity()).thenReturn(10);
        when(retries.droppedCount()).thenReturn(1L);

        assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);
    }
}
