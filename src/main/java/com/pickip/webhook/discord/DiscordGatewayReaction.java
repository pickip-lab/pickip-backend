package com.pickip.webhook.discord;

record DiscordGatewayReaction(String sessionKey, long sequence, String guildId, String actorUserId,
                              String channelId, String messageId, String emojiName, String customEmojiId) {
    String eventId() { return sessionKey + ":" + sequence; }
}
