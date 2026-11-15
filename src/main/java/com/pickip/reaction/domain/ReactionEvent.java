package com.pickip.reaction.domain;

import com.pickip.platform.domain.PlatformProvider;

public record ReactionEvent(PlatformProvider provider, String externalEventId,
                            String workspaceId, String actorUserId, String emoji,
                            String channelId, String messageId, boolean messageTarget) {}
