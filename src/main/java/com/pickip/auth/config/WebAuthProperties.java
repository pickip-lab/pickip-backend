package com.pickip.auth.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("pickip.auth.web")
public record WebAuthProperties(@NotBlank String origin, boolean secureCookie) {
}
