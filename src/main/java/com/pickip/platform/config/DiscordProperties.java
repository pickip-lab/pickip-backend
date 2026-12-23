package com.pickip.platform.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("pickip.platform.discord")
public record DiscordProperties(@NotBlank String clientId, @NotBlank String clientSecret,
                                @NotBlank String botToken, @NotBlank String redirectUri,
                                @NotBlank String authorizationUri, @NotBlank String tokenUri,
                                @NotBlank String currentUserUri, @NotBlank String currentMemberUri,
                                @NotBlank String botGuildUri, @NotBlank String currentGuildsUri,
                                @NotBlank String botMemberUri) {}
