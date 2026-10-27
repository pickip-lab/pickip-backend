package com.pickip.auth.dto.response;

import com.pickip.auth.service.AuthTokens;

import java.time.Instant;

public record AuthTokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        Instant accessTokenExpiresAt,
        Instant refreshTokenExpiresAt
) {
    public static AuthTokenResponse from(AuthTokens tokens) {
        return new AuthTokenResponse(
                tokens.accessToken(),
                tokens.refreshToken(),
                tokens.tokenType(),
                tokens.accessTokenExpiresAt(),
                tokens.refreshTokenExpiresAt()
        );
    }
}
