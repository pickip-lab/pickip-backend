package com.pickip.webhook.discord;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionEvent;
import com.pickip.reaction.emoji.discord.DiscordReactionEmojiNormalizer;
import com.pickip.reaction.service.ReactionEventService;
import org.springframework.stereotype.Component;

@Component
public class DiscordReactionGatewayHandler {
    private final DiscordReactionEmojiNormalizer emojis;
    private final ReactionEventService reactions;

    public DiscordReactionGatewayHandler(DiscordReactionEmojiNormalizer emojis, ReactionEventService reactions) {
        this.emojis = emojis;
        this.reactions = reactions;
    }

    void accept(DiscordGatewayReaction reaction) {
        accept(reaction.sessionKey(), reaction.sequence(), reaction.guildId(), reaction.actorUserId(),
                reaction.channelId(), reaction.messageId(), reaction.emojiName(), reaction.customEmojiId());
    }

    public void accept(String sessionKey, long sequence, String guildId, String actorUserId,
                       String channelId, String messageId, String emojiName, String customEmojiId) {
        if (sessionKey == null || sessionKey.isBlank() || sequence < 0
                || !snowflake(guildId) || !snowflake(actorUserId)
                || !snowflake(channelId) || !snowflake(messageId)) return;
        String emoji;
        try {
            emoji = emojis.normalize(customEmojiId == null ? emojiName : "custom:" + customEmojiId);
        } catch (ApiException exception) {
            return;
        }
        String externalId = sessionKey + ":" + sequence;
        if (externalId.length() > 255) return;
        reactions.accept(new ReactionEvent(PlatformProvider.DISCORD, externalId,
                guildId, actorUserId, emoji, channelId, messageId, true));
    }

    private boolean snowflake(String id) { return id != null && id.matches("[0-9]{1,20}"); }
}
