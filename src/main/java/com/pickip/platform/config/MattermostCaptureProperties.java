package com.pickip.platform.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("pickip.platform.mattermost.capture")
public record MattermostCaptureProperties(boolean websocketEnabled, @Min(1) int retryCapacity,
                                          Duration retryInitialDelay, Duration retryMaxDelay) {}
