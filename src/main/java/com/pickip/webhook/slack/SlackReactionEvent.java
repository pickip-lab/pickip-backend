package com.pickip.webhook.slack;

import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionEvent;

public record SlackReactionEvent(String eventId, String workspaceId, String actorUserId,
                                 String reaction, String itemType, String channelId, String messageTs) {
    public ReactionEvent toDomain() {
        return new ReactionEvent(PlatformProvider.SLACK, eventId, workspaceId, actorUserId,
                reaction, channelId, messageTs,
                "message".equals(itemType) && channelId != null && messageTs != null);
    }
}
