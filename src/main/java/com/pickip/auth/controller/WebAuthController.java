package com.pickip.auth.controller;

import com.pickip.auth.config.WebAuthProperties;
import com.pickip.auth.dto.request.WebExchangeRequest;
import com.pickip.auth.dto.response.WebAccessTokenResponse;
import com.pickip.auth.service.AuthService;
import com.pickip.auth.service.AuthTokens;
import com.pickip.common.exception.ApiException;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth/web")
public class WebAuthController {
    private static final String REFRESH_COOKIE = "pickip_refresh";
    private static final String COOKIE_PATH = "/api/v1/auth/web";

    private final AuthService authService;
    private final WebAuthProperties properties;
    private final Clock clock;

    public WebAuthController(AuthService authService, WebAuthProperties properties, Clock clock) {
        this.authService = authService;
        this.properties = properties;
        this.clock = clock;
    }

    @PostMapping("/exchange")
    public ResponseEntity<WebAccessTokenResponse> exchange(
            @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin,
            @Valid @RequestBody WebExchangeRequest request
    ) {
        requireAllowedOrigin(origin);
        AuthTokens tokens = authService.exchange(request.code(), request.codeVerifier(), "web:" + UUID.randomUUID());
        return tokenResponse(tokens);
    }

    @PostMapping("/refresh")
    public ResponseEntity<WebAccessTokenResponse> refresh(
            @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin,
            @CookieValue(value = REFRESH_COOKIE, required = false) String refreshToken
    ) {
        requireAllowedOrigin(origin);
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Refresh Token이 없습니다.");
        }
        return tokenResponse(authService.refresh(refreshToken));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin,
            @CookieValue(value = REFRESH_COOKIE, required = false) String refreshToken
    ) {
        requireAllowedOrigin(origin);
        if (refreshToken != null && !refreshToken.isBlank()) {
            authService.logout(refreshToken);
        }
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .build();
    }

    private ResponseEntity<WebAccessTokenResponse> tokenResponse(AuthTokens tokens) {
        Duration maxAge = Duration.between(clock.instant(), tokens.refreshTokenExpiresAt());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie(tokens.refreshToken(), maxAge).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(WebAccessTokenResponse.from(tokens));
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(properties.secureCookie())
                .sameSite("Strict")
                .path(COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }

    private void requireAllowedOrigin(String origin) {
        if (!properties.origin().equals(origin)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INVALID_WEB_ORIGIN", "허용되지 않은 웹 요청 출처입니다.");
        }
    }
}
