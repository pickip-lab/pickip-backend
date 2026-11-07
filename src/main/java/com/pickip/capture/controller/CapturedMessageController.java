package com.pickip.capture.controller;

import com.pickip.capture.dto.CapturedMessagePageResponse;
import com.pickip.capture.dto.CapturedMessageResponse;
import com.pickip.capture.service.CapturedMessageQueryService;
import com.pickip.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/messages")
public class CapturedMessageController {
    private final CapturedMessageQueryService service;

    public CapturedMessageController(CapturedMessageQueryService service) { this.service = service; }

    @GetMapping
    public CapturedMessagePageResponse list(JwtAuthenticationToken authentication,
                                            @RequestParam(required = false) String category,
                                            @RequestParam(required = false) String provider,
                                            @RequestParam(required = false) String cursor,
                                            @RequestParam(defaultValue = "20") int size) {
        return service.list(userId(authentication), category, provider, cursor, size);
    }

    @GetMapping("/{messageId}")
    public CapturedMessageResponse detail(JwtAuthenticationToken authentication, @PathVariable Long messageId) {
        return service.detail(userId(authentication), messageId);
    }

    private Long userId(JwtAuthenticationToken authentication) {
        try {
            return Long.valueOf(authentication.getToken().getSubject());
        } catch (NumberFormatException exception) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_ACCESS_TOKEN",
                    "Access Token의 사용자 식별자가 올바르지 않습니다.");
        }
    }
}
