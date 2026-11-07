package com.pickip.platform.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("pickip.platform.slack")
public record SlackProperties(@NotBlank String clientId, @NotBlank String clientSecret,
                              @NotBlank String signingSecret,
                              @NotBlank String redirectUri, @NotBlank String authorizationUri,
                              @NotBlank String tokenUri, @NotBlank String botScopes,
                              @NotBlank String reactionsGetUri, @NotBlank String conversationInfoUri,
                              @NotBlank String userInfoUri) {}
