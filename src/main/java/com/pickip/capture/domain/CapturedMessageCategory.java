package com.pickip.capture.domain;

import com.pickip.reaction.domain.ReactionCategory;

public record CapturedMessageCategory(ReactionCategory category, String triggerEmoji) {}
