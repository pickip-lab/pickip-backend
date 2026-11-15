package com.pickip.common.maintenance;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("pickip.maintenance")
public record MaintenanceProperties(@NotNull Duration eventRetention,
                                    @NotNull Duration connectionWaitLimit,
                                    @NotNull Duration authRetention,
                                    @Positive int batchSize) {
    public MaintenanceProperties {
        if (eventRetention != null && (eventRetention.isZero() || eventRetention.isNegative()))
            throw new IllegalArgumentException("eventRetention");
        if (connectionWaitLimit != null && (connectionWaitLimit.isZero() || connectionWaitLimit.isNegative()))
            throw new IllegalArgumentException("connectionWaitLimit");
        if (authRetention != null && (authRetention.isZero() || authRetention.isNegative()))
            throw new IllegalArgumentException("authRetention");
        if (eventRetention != null && connectionWaitLimit != null
                && connectionWaitLimit.compareTo(eventRetention) > 0)
            throw new IllegalArgumentException("connectionWaitLimit must not exceed eventRetention");
    }
}
