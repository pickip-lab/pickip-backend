package com.pickip.capture;

import com.pickip.TestcontainersConfiguration;
import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.service.CaptureCoordinator;
import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.MessageSource;
import com.pickip.capture.source.MessageSourceRegistry;
import com.pickip.capture.source.slack.SlackMessageSource;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.service.CredentialCipher;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CaptureIntegrationTests {
    private static final String TS = "1234567890.123456";
    private static final MessageSnapshot FIRST = new MessageSnapshot("first version", "U-AUTHOR", "Author",
            "general", "https://example.slack.com/archives/C1/p1234567890123456",
            Instant.parse("2009-02-13T23:31:30.123456Z"));
    @Autowired JdbcTemplate jdbc;
    @Autowired CredentialCipher cipher;
    @Autowired CaptureCoordinator coordinator;
    @MockitoSpyBean SlackMessageSource source;
    @MockitoSpyBean MessageSourceRegistry sources;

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
    void reactionsOnSameMessageSaveOneImmutableSnapshotAndDistinctCategories() {
        Long connection = connection("CONNECTED");
        event("EV1", connection, "white_check_mark", "DECISION");
        event("EV2", connection, "bulb", "IDEA");
        doReturn(FIRST, new MessageSnapshot("edited version", "U-AUTHOR", "Author", "general", null,
                FIRST.createdAt())).when(source).fetch("xoxb-test-token", "C1", TS);

        assertThat(coordinator.processNext()).isTrue();
        assertThat(coordinator.processNext()).isTrue();
        assertThat(coordinator.processNext()).isFalse();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM captured_messages", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT message_text FROM captured_messages", String.class))
                .isEqualTo("first version");
        assertThat(jdbc.queryForObject("SELECT workspace_name FROM captured_messages", String.class))
                .isEqualTo("Team");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM captured_message_categories", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT category FROM captured_message_categories ORDER BY category", String.class))
                .containsExactly("DECISION", "IDEA");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events WHERE status = 'CAPTURED'", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT captured_message_id) FROM reaction_events", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void transientFailureRetriesAndCapturesAfterNextDueTime() {
        Long connection = connection("CONNECTED");
        event("EV3", connection, "bulb", "IDEA");
        doThrow(new CaptureSourceException("ratelimited", true)).doReturn(FIRST)
                .when(source).fetch("xoxb-test-token", "C1", TS);

        assertThat(coordinator.processNext()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'EV3'", String.class))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT attempts FROM reaction_events WHERE external_event_id = 'EV3'", Integer.class))
                .isEqualTo(1);
        assertThat(coordinator.processNext()).isFalse();
        jdbc.update("UPDATE reaction_events SET next_attempt_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE external_event_id = 'EV3'");
        assertThat(coordinator.processNext()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'EV3'", String.class))
                .isEqualTo("CAPTURED");
        assertThat(jdbc.queryForObject("SELECT attempts FROM reaction_events WHERE external_event_id = 'EV3'", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void disconnectedAccountIsIgnoredAndPermanentSourceErrorFails() {
        Long disconnected = connection("DISCONNECTED");
        event("EV4", disconnected, "bulb", "IDEA");
        assertThat(coordinator.processNext()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'EV4'", String.class))
                .isEqualTo("IGNORED");
        verify(source, never()).fetch("xoxb-test-token", "C1", TS);

        jdbc.update("UPDATE platform_connections SET status = 'CONNECTED' WHERE id = ?", disconnected);
        event("EV5", disconnected, "bulb", "IDEA");
        doThrow(new CaptureSourceException("message_not_found", false))
                .when(source).fetch("xoxb-test-token", "C1", TS);
        assertThat(coordinator.processNext()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'EV5'", String.class))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT last_error FROM reaction_events WHERE external_event_id = 'EV5'", String.class))
                .isEqualTo("message_not_found");
    }

    @Test
    void expiredLeaseCanBeReclaimedAfterWorkerCrash() {
        Long connection = connection("CONNECTED");
        event("EV6", connection, "bulb", "IDEA");
        jdbc.update("""
                UPDATE reaction_events
                SET status = 'PROCESSING', attempts = 1, lease_until = CURRENT_TIMESTAMP - INTERVAL '1 second'
                WHERE external_event_id = 'EV6'
                """);
        doReturn(FIRST).when(source).fetch("xoxb-test-token", "C1", TS);
        assertThat(coordinator.processNext()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'EV6'", String.class))
                .isEqualTo("CAPTURED");
        assertThat(jdbc.queryForObject("SELECT attempts FROM reaction_events WHERE external_event_id = 'EV6'", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void captureRoutesAnEventToItsProviderSource() {
        Long connection = connection("CONNECTED", "DISCORD");
        event("EV-DISCORD", connection, "bulb", "IDEA", "DISCORD");
        MessageSource discord = mock(MessageSource.class);
        doReturn(discord).when(sources).get(PlatformProvider.DISCORD);
        doReturn(FIRST).when(discord).fetch("discord-test-token", "C1", TS);

        assertThat(coordinator.processNext()).isTrue();
        verify(discord).fetch("discord-test-token", "C1", TS);
        assertThat(jdbc.queryForObject("SELECT provider FROM captured_messages", String.class))
                .isEqualTo("DISCORD");
        assertThat(jdbc.queryForObject("""
                SELECT status FROM reaction_events WHERE provider = 'DISCORD' AND external_event_id = 'EV-DISCORD'
                """, String.class)).isEqualTo("CAPTURED");
    }

    @Test
    void captureTablesUseIdentityWithoutForeignKeys() {
        for (String table : new String[]{"captured_messages", "captured_message_categories"}) {
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name = ?
                      AND column_name = 'id' AND data_type = 'bigint' AND is_identity = 'YES'
                    """, Integer.class, table)).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_schema = 'public' AND table_name IN ('captured_messages', 'captured_message_categories')
                  AND constraint_type = 'FOREIGN KEY'
                """, Integer.class)).isZero();
    }

    private Long connection(String status) {
        return connection(status, "SLACK");
    }

    private Long connection(String status, String provider) {
        Long user = jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES ('ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class);
        Long installation = jdbc.queryForObject("""
                INSERT INTO platform_installations
                    (provider, external_workspace_id, external_workspace_name, encrypted_credential, status, connected_at)
                VALUES (?, 'T1', 'Team', ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, provider, cipher.encrypt(
                "DISCORD".equals(provider) ? "discord-test-token" : "xoxb-test-token"));
        return jdbc.queryForObject("""
                INSERT INTO platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (?, ?, 'T1', 'Team', 'U-ACTOR', ?, ?, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, user, provider, installation, status);
    }

    private void event(String id, Long connection, String emoji, String category) {
        event(id, connection, emoji, category, "SLACK");
    }

    private void event(String id, Long connection, String emoji, String category, String provider) {
        jdbc.update("""
                INSERT INTO reaction_events
                    (provider, external_event_id, workspace_id, actor_user_id, reaction, channel_id,
                     message_ts, connection_id, category, status, received_at)
                VALUES (?, ?, 'T1', 'U-ACTOR', ?, 'C1', ?, ?, ?, 'PENDING', CURRENT_TIMESTAMP)
                """, provider, id, emoji, TS, connection, category);
    }
}
