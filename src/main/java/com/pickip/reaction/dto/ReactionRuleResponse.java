package com.pickip.reaction.dto;

import com.pickip.reaction.domain.ReactionCategory;
import com.pickip.reaction.domain.ReactionRule;
import java.time.Instant;

public record ReactionRuleResponse(Long id, String emoji, ReactionCategory category,
                                   Instant createdAt, Instant updatedAt) {
    public static ReactionRuleResponse from(ReactionRule rule) {
        return new ReactionRuleResponse(rule.getId(), rule.getEmoji(), rule.getCategory(),
                rule.getCreatedAt(), rule.getUpdatedAt());
    }
}
