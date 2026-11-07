package com.pickip.reaction.dto;

import com.pickip.reaction.domain.ReactionCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ReactionRuleRequest(@NotBlank String emoji, @NotNull ReactionCategory category) {}
