package com.pickip.platform.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("pickip.platform.discord.capture.retry")
public record DiscordGatewayRetryProperties(@Min(1) int capacity,
                                            @NotNull Duration initialDelay,
                                            @NotNull Duration maxDelay) {}
