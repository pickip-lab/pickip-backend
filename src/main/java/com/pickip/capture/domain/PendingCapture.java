package com.pickip.capture.domain;

import com.pickip.reaction.domain.ReactionCategory;

public record PendingCapture(Long eventId, Long connectionId, String workspaceId,
                             String channelId, String messageTs, String emoji,
                             ReactionCategory category, int attempts) {}
