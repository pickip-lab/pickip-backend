package com.pickip.platform.controller;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.dto.PlatformConnectionResponse;
import com.pickip.platform.service.PlatformConnectionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/platform-connections")
public class PlatformConnectionController {
    private final PlatformConnectionService service;

    public PlatformConnectionController(PlatformConnectionService service) { this.service = service; }

    @GetMapping("/slack/authorize")
    public ResponseEntity<Void> authorize(JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(service.begin(userId(authentication), PlatformProvider.SLACK)).build();
    }

    @GetMapping("/slack/callback")
    public ResponseEntity<Void> callback(@RequestParam String code, @RequestParam String state) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(service.complete(PlatformProvider.SLACK, code, state)).build();
    }

    @GetMapping
    public List<PlatformConnectionResponse> list(JwtAuthenticationToken authentication) {
        return service.list(userId(authentication)).stream().map(PlatformConnectionResponse::from).toList();
    }

    @DeleteMapping("/{connectionId}")
    public ResponseEntity<Void> disconnect(JwtAuthenticationToken authentication, @PathVariable Long connectionId) {
        service.disconnect(userId(authentication), connectionId);
        return ResponseEntity.noContent().build();
    }

    private Long userId(JwtAuthenticationToken authentication) {
        try {
            return Long.valueOf(authentication.getToken().getSubject());
        } catch (NumberFormatException exception) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_ACCESS_TOKEN", "Access Token의 사용자 식별자가 올바르지 않습니다.");
        }
    }
}
