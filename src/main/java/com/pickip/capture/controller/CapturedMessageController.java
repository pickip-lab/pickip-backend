package com.pickip.capture.controller;

import com.pickip.capture.dto.CapturedMessagePageResponse;
import com.pickip.capture.dto.CapturedMessageResponse;
import com.pickip.capture.dto.UpdateMessageCategoriesRequest;
import com.pickip.capture.service.CapturedMessageMutationService;
import com.pickip.capture.service.CapturedMessageQueryService;
import com.pickip.common.exception.ApiException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/messages")
public class CapturedMessageController {
    private final CapturedMessageQueryService service;
    private final CapturedMessageMutationService mutations;

    public CapturedMessageController(CapturedMessageQueryService service,
                                     CapturedMessageMutationService mutations) {
        this.service = service;
        this.mutations = mutations;
    }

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

    @PutMapping("/{messageId}/categories")
    public CapturedMessageResponse replaceCategories(JwtAuthenticationToken authentication,
                                                     @PathVariable Long messageId,
                                                     @Valid @RequestBody UpdateMessageCategoriesRequest request) {
        return mutations.replaceCategories(userId(authentication), messageId, request.categories());
    }

    @DeleteMapping("/{messageId}/categories")
    public CapturedMessageResponse resetCategories(JwtAuthenticationToken authentication,
                                                   @PathVariable Long messageId) {
        return mutations.resetCategories(userId(authentication), messageId);
    }

    @DeleteMapping("/{messageId}")
    public ResponseEntity<Void> delete(JwtAuthenticationToken authentication, @PathVariable Long messageId) {
        mutations.delete(userId(authentication), messageId);
        return ResponseEntity.noContent().build();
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
