package com.pickip.auth.controller;

import com.pickip.auth.domain.SocialProvider;
import com.pickip.auth.dto.request.ExchangeTokenRequest;
import com.pickip.auth.dto.request.RefreshTokenRequest;
import com.pickip.auth.dto.response.AuthTokenResponse;
import com.pickip.auth.dto.response.UserResponse;
import com.pickip.auth.service.AuthService;
import com.pickip.common.exception.ApiException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@Validated
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/oauth/{provider}/authorize")
    public ResponseEntity<Void> authorize(
            @PathVariable String provider,
            @RequestParam String appRedirectUri,
            @RequestParam String codeChallenge
    ) {
        URI location = authService.beginSocialLogin(
                SocialProvider.fromPath(provider), appRedirectUri, codeChallenge
        );
        return ResponseEntity.status(HttpStatus.FOUND).location(location).build();
    }

    @GetMapping("/oauth/{provider}/callback")
    public ResponseEntity<Void> callback(
            @PathVariable String provider,
            @RequestParam String code,
            @RequestParam String state
    ) {
        URI location = authService.completeSocialLogin(SocialProvider.fromPath(provider), code, state);
        return ResponseEntity.status(HttpStatus.FOUND).location(location).build();
    }

    @PostMapping("/oauth/exchange")
    public AuthTokenResponse exchange(@Valid @RequestBody ExchangeTokenRequest request) {
        return AuthTokenResponse.from(authService.exchange(
                request.code(), request.codeVerifier(), request.deviceId()
        ));
    }

    @PostMapping("/refresh")
    public AuthTokenResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return AuthTokenResponse.from(authService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public UserResponse me(JwtAuthenticationToken authentication) {
        try {
            return UserResponse.from(authService.getUser(Long.valueOf(authentication.getToken().getSubject())));
        } catch (NumberFormatException exception) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_ACCESS_TOKEN", "Access Token의 사용자 식별자가 올바르지 않습니다.");
        }
    }
}
