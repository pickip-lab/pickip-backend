package com.pickip.webhook.mattermost;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component("mattermostWebSocketHealthIndicator")
@ConditionalOnProperty(prefix = "pickip.platform.mattermost", name = "enabled", havingValue = "true")
public class MattermostWebSocketHealthIndicator implements HealthIndicator {
    private final MattermostWebSocketLifecycle lifecycle;
    private final MattermostReactionRetryQueue retries;
    private final MattermostReactionMapper mapper;

    public MattermostWebSocketHealthIndicator(MattermostWebSocketLifecycle lifecycle,
                                              MattermostReactionRetryQueue retries, MattermostReactionMapper mapper) {
        this.lifecycle = lifecycle;
        this.retries = retries;
        this.mapper = mapper;
    }

    @Override
    public Health health() {
        String status = lifecycle.status();
        int pending = retries.pendingCount();
        boolean available = ("DISABLED".equals(status)
                || "CONNECTED".equals(status)) && pending < retries.capacity()
                && retries.droppedCount() == 0 && mapper.invalidEventCount() == 0;
        return (available ? Health.up() : Health.down())
                .withDetail("websocket", status)
                .withDetail("retryPending", pending)
                .withDetail("retryCapacity", retries.capacity())
                .withDetail("retryRecovered", retries.recoveredCount())
                .withDetail("retryDropped", retries.droppedCount())
                .withDetail("invalidEvents", mapper.invalidEventCount())
                .build();
    }
}
