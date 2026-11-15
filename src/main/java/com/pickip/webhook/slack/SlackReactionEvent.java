package com.pickip.webhook.slack;

import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionEvent;

public record SlackReactionEvent(String eventId, String workspaceId, String actorUserId,
                                 String reaction, String itemType, String channelType,
                                 String channelId, String messageTs) {
    public ReactionEvent toDomain() {
        return new ReactionEvent(PlatformProvider.SLACK, eventId, workspaceId, actorUserId,
                reaction, channelId, messageTs,
                "message".equals(itemType) && channelId != null && messageTs != null && !isDirectMessage());
    }

    public boolean isDirectMessage() {
        return (channelId != null && channelId.startsWith("D"))
                || "im".equals(channelType) || "mpim".equals(channelType);
    }
}
