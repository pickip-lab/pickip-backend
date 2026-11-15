package com.pickip.webhook.mattermost;

import com.pickip.platform.config.MattermostProperties;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionEvent;
import com.pickip.reaction.emoji.mattermost.MattermostReactionEmojiNormalizer;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.mattermost", name = "enabled", havingValue = "true")
public class MattermostReactionMapper {
    private static final Logger log = LoggerFactory.getLogger(MattermostReactionMapper.class);
    private final AtomicLong invalidEvents = new AtomicLong();
    private final ObjectMapper mapper;
    private final MattermostReactionEmojiNormalizer emojis;
    private final String workspaceId;

    public MattermostReactionMapper(ObjectMapper mapper, MattermostReactionEmojiNormalizer emojis,
                                    MattermostProperties properties) {
        this.mapper = mapper;
        this.emojis = emojis;
        this.workspaceId = properties.serverUrl().strip().replaceAll("/+$", "");
    }

    public Optional<ReactionEvent> map(String frame) {
        try {
            JsonNode event = mapper.readTree(frame);
            if (!"reaction_added".equals(text(event, "event"))) return Optional.empty();
            JsonNode data = event.path("data");
            JsonNode reactionValue = data.path("reaction");
            // Mattermost sends the reaction as a JSON string inside the WebSocket event.
            JsonNode reaction = reactionValue.isTextual()
                    ? mapper.readTree(reactionValue.textValue()) : reactionValue;
            String actor = text(reaction, "user_id");
            String post = text(reaction, "post_id");
            String channel = text(reaction, "channel_id");
            String broadcastChannel = text(event.path("broadcast"), "channel_id");
            if (channel == null) channel = broadcastChannel;
            String rawEmoji = text(reaction, "emoji_name");
            long created = reaction.path("create_at").asLong(0);
            if (!id(actor) || !id(post) || !id(channel) || created <= 0
                    || (broadcastChannel != null && !broadcastChannel.equals(channel))) return invalid();
            String emoji = emojis.normalize(rawEmoji);
            String key = workspaceId + '\n' + actor + '\n' + post + '\n' + emoji + '\n' + created;
            return Optional.of(new ReactionEvent(PlatformProvider.MATTERMOST,
                    "reaction:" + sha256(key), workspaceId, actor, emoji, channel, post, true));
        } catch (RuntimeException exception) {
            invalidEvents.incrementAndGet();
            log.warn("Mattermost Reaction 이벤트 해석 실패: {}", exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public long invalidEventCount() { return invalidEvents.get(); }

    private Optional<ReactionEvent> invalid() {
        invalidEvents.incrementAndGet();
        log.warn("Mattermost Reaction 이벤트 필수 값이 올바르지 않습니다.");
        return Optional.empty();
    }

    private static String text(JsonNode node, String name) {
        JsonNode value = node.path(name);
        return value.isTextual() && !value.textValue().isBlank() ? value.textValue() : null;
    }

    private static boolean id(String value) { return value != null && value.matches("[a-z0-9]{26}"); }

    private static String sha256(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
