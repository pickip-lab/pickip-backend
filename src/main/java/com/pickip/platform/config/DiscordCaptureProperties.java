package com.pickip.platform.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("pickip.platform.discord.capture")
public record DiscordCaptureProperties(boolean gatewayEnabled,
                                       @NotBlank String messageUri,
                                       @NotBlank String channelUri) {}
