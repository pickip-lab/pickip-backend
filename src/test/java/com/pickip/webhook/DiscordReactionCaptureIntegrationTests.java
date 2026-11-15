package com.pickip.webhook;

import com.pickip.TestcontainersConfiguration;
import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.service.CaptureCoordinator;
import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.discord.DiscordMessageSource;
import com.pickip.platform.service.CredentialCipher;
import com.pickip.webhook.discord.DiscordReactionGatewayHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DiscordReactionCaptureIntegrationTests {
    private static final String GUILD = "100";
    private static final String ACTOR = "200";
    private static final String CHANNEL = "300";
    private static final String MESSAGE = "400";

    @Autowired JdbcTemplate jdbc;
    @Autowired CredentialCipher cipher;
    @Autowired DiscordReactionGatewayHandler handler;
    @Autowired CaptureCoordinator coordinator;
    @MockitoSpyBean DiscordMessageSource source;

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
    void savesDiscordReactionOnceForMatchingGuildUserAndRule() {
        connect("✅", "DECISION");
        doReturn(new MessageSnapshot("Decision text", "500", "Author", "general",
                "https://discord.com/channels/100/300/400", Instant.parse("2026-11-15T01:02:03Z")))
                .when(source).fetch("bot-token", CHANNEL, MESSAGE);

        handler.accept("session-1", 10, GUILD, ACTOR, CHANNEL, MESSAGE, "✅\uFE0F", null);
        handler.accept("session-1", 10, GUILD, ACTOR, CHANNEL, MESSAGE, "✅\uFE0F", null);
        handler.accept("session-1", 11, GUILD, "999", CHANNEL, MESSAGE, "✅\uFE0F", null);
        handler.accept("session-1", 12, GUILD, ACTOR, CHANNEL, MESSAGE, "🔥", null);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events WHERE status = 'PENDING'", Integer.class))
                .isEqualTo(1);
        assertThat(coordinator.processNext()).isTrue();
        assertThat(coordinator.processNext()).isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'session-1:10'", String.class))
                .isEqualTo("CAPTURED");
        assertThat(jdbc.queryForObject("SELECT provider FROM captured_messages", String.class)).isEqualTo("DISCORD");
        assertThat(jdbc.queryForObject("SELECT message_text FROM captured_messages", String.class))
                .isEqualTo("Decision text");
        assertThat(jdbc.queryForObject("SELECT category FROM captured_message_categories", String.class))
                .isEqualTo("DECISION");
    }

    @Test
    void customEmojiAndRateLimitDelayFlowThroughInbox() {
        connect("custom:12345678901234567890", "IDEA");
        doThrow(new CaptureSourceException("DISCORD_RATE_LIMITED", true, false, Duration.ofSeconds(30)))
                .when(source).fetch("bot-token", CHANNEL, MESSAGE);

        handler.accept("session-2", 13, GUILD, ACTOR, CHANNEL, MESSAGE, "anything", "12345678901234567890");
        Instant before = Instant.now();
        assertThat(coordinator.processNext()).isTrue();
        OffsetDateTime next = jdbc.queryForObject("""
                SELECT next_attempt_at FROM reaction_events WHERE external_event_id = 'session-2:13'
                """, OffsetDateTime.class);

        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'session-2:13'", String.class))
                .isEqualTo("PENDING");
        assertThat(next.toInstant()).isAfterOrEqualTo(before.plusSeconds(30));
        assertThat(coordinator.processNext()).isFalse();
    }

    private void connect(String emoji, String category) {
        Long user = jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES ('ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class);
        Long installation = jdbc.queryForObject("""
                INSERT INTO platform_installations
                    (provider, external_workspace_id, external_workspace_name, encrypted_credential, status, connected_at)
                VALUES ('DISCORD', ?, 'Server', ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, GUILD, cipher.encrypt("bot-token"));
        Long connection = jdbc.queryForObject("""
                INSERT INTO platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (?, 'DISCORD', ?, 'Server', ?, ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, user, GUILD, ACTOR, installation);
        jdbc.update("""
                INSERT INTO reaction_rules (connection_id, emoji, category, created_at, updated_at)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, connection, emoji, category);
    }
}
