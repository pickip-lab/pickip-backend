package com.pickip.webhook.discord;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component("discordGatewayHealthIndicator")
@ConditionalOnProperty(prefix = "pickip.platform.discord", name = "enabled", havingValue = "true")
public class DiscordGatewayHealthIndicator implements HealthIndicator {
    private final DiscordGatewayLifecycle lifecycle;
    private final DiscordGatewayRetryQueue retries;

    public DiscordGatewayHealthIndicator(DiscordGatewayLifecycle lifecycle, DiscordGatewayRetryQueue retries) {
        this.lifecycle = lifecycle;
        this.retries = retries;
    }

    @Override
    public Health health() {
        String gateway = lifecycle.status();
        int pending = retries.pendingCount();
        boolean available = "DISABLED".equals(gateway)
                || ("CONNECTED".equals(gateway) && pending < retries.capacity()
                        && retries.droppedCount() == 0);
        return (available ? Health.up() : Health.down())
                .withDetail("gateway", gateway)
                .withDetail("retryPending", pending)
                .withDetail("retryCapacity", retries.capacity())
                .withDetail("retryRecovered", retries.recoveredCount())
                .withDetail("retryDropped", retries.droppedCount())
                .build();
    }
}
