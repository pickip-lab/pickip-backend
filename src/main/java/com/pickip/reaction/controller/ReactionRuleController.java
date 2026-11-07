package com.pickip.reaction.controller;

import com.pickip.common.exception.ApiException;
import com.pickip.reaction.dto.ReactionRuleRequest;
import com.pickip.reaction.dto.ReactionRuleResponse;
import com.pickip.reaction.service.ReactionRuleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import java.util.List;

@RestController
@RequestMapping("/api/v1/platform-connections/{connectionId}/reaction-rules")
public class ReactionRuleController {
    private final ReactionRuleService service;

    public ReactionRuleController(ReactionRuleService service) { this.service = service; }

    @GetMapping
    public List<ReactionRuleResponse> list(JwtAuthenticationToken authentication, @PathVariable Long connectionId) {
        return service.list(userId(authentication), connectionId).stream().map(ReactionRuleResponse::from).toList();
    }

    @PostMapping
    public ResponseEntity<ReactionRuleResponse> create(JwtAuthenticationToken authentication,
                                                        @PathVariable Long connectionId,
                                                        @Valid @RequestBody ReactionRuleRequest request) {
        ReactionRuleResponse response = ReactionRuleResponse.from(service.create(
                userId(authentication), connectionId, request.emoji(), request.category()));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{ruleId}").buildAndExpand(response.id()).toUri()).body(response);
    }

    @PutMapping("/{ruleId}")
    public ReactionRuleResponse update(JwtAuthenticationToken authentication, @PathVariable Long connectionId,
                                       @PathVariable Long ruleId, @Valid @RequestBody ReactionRuleRequest request) {
        return ReactionRuleResponse.from(service.update(userId(authentication), connectionId,
                ruleId, request.emoji(), request.category()));
    }

    @DeleteMapping("/{ruleId}")
    public ResponseEntity<Void> delete(JwtAuthenticationToken authentication, @PathVariable Long connectionId,
                                       @PathVariable Long ruleId) {
        service.delete(userId(authentication), connectionId, ruleId);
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
