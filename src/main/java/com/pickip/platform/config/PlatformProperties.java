package com.pickip.platform.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import java.time.Duration;

@Validated
@ConfigurationProperties("pickip.platform")
public record PlatformProperties(@NotNull Duration connectionAttemptTtl,
                                 @NotBlank String credentialKey,
                                 @NotBlank String appRedirectUri,
                                 @NotBlank String webRedirectUri) {}
