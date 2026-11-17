package com.pickip.auth.dto.response;

import com.pickip.auth.service.AuthTokens;

import java.time.Instant;

public record WebAccessTokenResponse(String accessToken, String tokenType, Instant accessTokenExpiresAt) {
    public static WebAccessTokenResponse from(AuthTokens tokens) {
        return new WebAccessTokenResponse(tokens.accessToken(), tokens.tokenType(), tokens.accessTokenExpiresAt());
    }
}
