package com.pickip.platform.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("pickip.platform.mattermost")
public record MattermostProperties(@NotBlank String serverUrl, @NotBlank String clientId,
                                   @NotBlank String clientSecret, @NotBlank String botToken,
                                   @NotBlank String redirectUri) {}
