package com.pickip.capture.domain;

import com.pickip.reaction.domain.ReactionCategory;
import com.pickip.platform.domain.PlatformProvider;

public record PendingCapture(Long eventId, PlatformProvider provider, Long connectionId, String workspaceId,
                             String channelId, String messageId, String emoji,
                             ReactionCategory category, int attempts) {}
