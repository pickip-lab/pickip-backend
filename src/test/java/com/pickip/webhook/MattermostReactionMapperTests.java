package com.pickip.webhook;

import com.pickip.platform.config.MattermostProperties;
import com.pickip.reaction.emoji.mattermost.MattermostReactionEmojiNormalizer;
import com.pickip.webhook.mattermost.MattermostReactionMapper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class MattermostReactionMapperTests {
    private static final String ACTOR = "aaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String POST = "bbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String CHANNEL = "cccccccccccccccccccccccccc";
    private final MattermostReactionMapper mapper = new MattermostReactionMapper(new ObjectMapper(),
            new MattermostReactionEmojiNormalizer(),
            new MattermostProperties("https://mattermost.example", "id", "secret", "token", "callback"));

    @Test
    void decodesJsonStringReactionAndDerivesStableEventId() {
        String frame = frame(123, ACTOR, "white_check_mark");
        var event = mapper.map(frame).orElseThrow();

        assertThat(event.workspaceId()).isEqualTo("https://mattermost.example");
        assertThat(event.actorUserId()).isEqualTo(ACTOR);
        assertThat(event.channelId()).isEqualTo(CHANNEL);
        assertThat(event.messageId()).isEqualTo(POST);
        assertThat(event.emoji()).isEqualTo("white_check_mark");
        assertThat(mapper.map(frame).orElseThrow().externalEventId()).isEqualTo(event.externalEventId());
        assertThat(mapper.map(frame(124, ACTOR, "white_check_mark")).orElseThrow().externalEventId())
                .isNotEqualTo(event.externalEventId());
    }

    @Test
    void ignoresUnrelatedAndMalformedFrames() {
        assertThat(mapper.map("{\"event\":\"reaction_removed\"}")).isEmpty();
        assertThat(mapper.map("not json")).isEmpty();
        assertThat(mapper.map(frame(123, "bad-id", "white_check_mark"))).isEmpty();
        assertThat(mapper.map(frame(123, ACTOR, "✅"))).isEmpty();
        assertThat(mapper.invalidEventCount()).isEqualTo(3);
    }

    private static String frame(long created, String actor, String emoji) {
        String reaction = "{\"user_id\":\"" + actor + "\",\"post_id\":\"" + POST
                + "\",\"emoji_name\":\"" + emoji + "\",\"create_at\":" + created + "}";
        return "{\"event\":\"reaction_added\",\"data\":{\"reaction\":\""
                + reaction.replace("\"", "\\\"") + "\"},\"broadcast\":{\"channel_id\":\"" + CHANNEL + "\"}}";
    }
}
