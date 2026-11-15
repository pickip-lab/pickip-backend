package com.pickip.webhook.mattermost;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("mattermostWebSocketHealthIndicator")
public class MattermostWebSocketHealthIndicator implements HealthIndicator {
    private final MattermostWebSocketLifecycle lifecycle;
    private final MattermostReactionRetryQueue retries;

    public MattermostWebSocketHealthIndicator(MattermostWebSocketLifecycle lifecycle,
                                              MattermostReactionRetryQueue retries) {
        this.lifecycle = lifecycle;
        this.retries = retries;
    }

    @Override
    public Health health() {
        String status = lifecycle.status();
        int pending = retries.pendingCount();
        boolean available = ("DISABLED".equals(status)
                || "CONNECTED".equals(status)) && pending < retries.capacity();
        return (available ? Health.up() : Health.down())
                .withDetail("websocket", status)
                .withDetail("retryPending", pending)
                .withDetail("retryCapacity", retries.capacity())
                .withDetail("retryRecovered", retries.recoveredCount())
                .withDetail("retryDropped", retries.droppedCount())
                .build();
    }
}
