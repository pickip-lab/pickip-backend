package com.pickip.webhook;

import com.pickip.TestcontainersConfiguration;
import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.service.CaptureCoordinator;
import com.pickip.capture.source.mattermost.MattermostMessageSource;
import com.pickip.platform.service.CredentialCipher;
import com.pickip.reaction.service.ReactionEventService;
import com.pickip.webhook.mattermost.MattermostReactionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class MattermostReactionCaptureIntegrationTests {
    private static final String SERVER = "http://localhost:8065";
    private static final String ACTOR = "aaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String POST = "bbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String CHANNEL = "cccccccccccccccccccccccccc";

    @Autowired JdbcTemplate jdbc;
    @Autowired CredentialCipher cipher;
    @Autowired MattermostReactionMapper mapper;
    @Autowired ReactionEventService reactions;
    @Autowired CaptureCoordinator coordinator;
    @MockitoSpyBean MattermostMessageSource source;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM captured_message_manual_categories");
        jdbc.update("DELETE FROM deleted_captured_messages");
        jdbc.update("DELETE FROM captured_message_categories");
        jdbc.update("DELETE FROM captured_messages");
        jdbc.update("DELETE FROM reaction_events");
        jdbc.update("DELETE FROM reaction_rules");
        jdbc.update("DELETE FROM platform_connection_attempts");
        jdbc.update("DELETE FROM platform_connections");
        jdbc.update("DELETE FROM platform_installations");
        jdbc.update("DELETE FROM social_login_attempts");
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM social_accounts");
        jdbc.update("DELETE FROM users");
    }

    @Test
    void capturesMatchedReactionOnce() {
        connect();
        doReturn(new MessageSnapshot("Decision text", "eeeeeeeeeeeeeeeeeeeeeeeeee", "Author", "general",
                "http://localhost:8065/team/pl/" + POST, Instant.parse("2026-11-15T01:02:03Z")))
                .when(source).fetch("bot-token", CHANNEL, POST);

        var matching = mapper.map(frame(ACTOR, "white_check_mark", 123)).orElseThrow();
        reactions.accept(matching);
        reactions.accept(matching);
        reactions.accept(mapper.map(frame("ffffffffffffffffffffffffff", "white_check_mark", 124)).orElseThrow());
        reactions.accept(mapper.map(frame(ACTOR, "bulb", 125)).orElseThrow());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events WHERE status = 'PENDING'", Integer.class))
                .isEqualTo(1);
        assertThat(coordinator.processNext()).isTrue();
        assertThat(coordinator.processNext()).isFalse();
        assertThat(jdbc.queryForObject("SELECT provider FROM captured_messages", String.class)).isEqualTo("MATTERMOST");
        assertThat(jdbc.queryForObject("SELECT message_text FROM captured_messages", String.class))
                .isEqualTo("Decision text");
        assertThat(jdbc.queryForObject("SELECT category FROM captured_message_categories", String.class))
                .isEqualTo("DECISION");
    }

    private void connect() {
        Long user = jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES ('ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class);
        Long installation = jdbc.queryForObject("""
                INSERT INTO platform_installations
                    (provider, external_workspace_id, external_workspace_name, encrypted_credential, status, connected_at)
                VALUES ('MATTERMOST', ?, 'Server', ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, SERVER, cipher.encrypt("bot-token"));
        Long connection = jdbc.queryForObject("""
                INSERT INTO platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (?, 'MATTERMOST', ?, 'Server', ?, ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, user, SERVER, ACTOR, installation);
        jdbc.update("""
                INSERT INTO reaction_rules (connection_id, emoji, category, created_at, updated_at)
                VALUES (?, 'white_check_mark', 'DECISION', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, connection);
    }

    private String frame(String actor, String emoji, long created) {
        String reaction = "{\"user_id\":\"" + actor + "\",\"post_id\":\"" + POST
                + "\",\"emoji_name\":\"" + emoji + "\",\"create_at\":" + created + "}";
        return "{\"event\":\"reaction_added\",\"data\":{\"reaction\":\""
                + reaction.replace("\"", "\\\"") + "\"},\"broadcast\":{\"channel_id\":\"" + CHANNEL + "\"}}";
    }
}
