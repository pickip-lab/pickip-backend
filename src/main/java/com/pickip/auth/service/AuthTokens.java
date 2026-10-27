package com.pickip.auth.service;

import java.time.Instant;

public record AuthTokens(
        String accessToken,
        String refreshToken,
        String tokenType,
        Instant accessTokenExpiresAt,
        Instant refreshTokenExpiresAt
) {
}
