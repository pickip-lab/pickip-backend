package com.pickip.webhook.slack;

public record SlackReactionEvent(String eventId, String workspaceId, String actorUserId,
                                 String reaction, String itemType, String channelId, String messageTs) {
    public boolean isMessage() {
        return "message".equals(itemType) && channelId != null && messageTs != null;
    }
}
