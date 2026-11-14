package com.pickip.capture;

import com.pickip.TestcontainersConfiguration;
import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.domain.PendingCapture;
import com.pickip.capture.repository.CaptureInboxRepository;
import com.pickip.capture.service.CaptureCoordinator;
import com.pickip.capture.service.CaptureFailureService;
import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.slack.SlackMessageSource;
import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.oauth.slack.SlackOAuthClient;
import com.pickip.platform.service.CredentialCipher;
import com.pickip.platform.service.PlatformConnectionService;
import com.pickip.webhook.slack.SlackEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SlackConnectionRecoveryIntegrationTests {
    private static final String TS = "1234567890.123456";
    private static final MessageSnapshot SNAPSHOT = new MessageSnapshot("saved text", "U-AUTHOR", "Author",
            "general", "https://example.slack.com/message", Instant.parse("2009-02-13T23:31:30.123456Z"));

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired CredentialCipher cipher;
    @Autowired CaptureCoordinator coordinator;
    @Autowired CaptureFailureService failures;
    @Autowired CaptureInboxRepository inbox;
    @Autowired PlatformConnectionService platforms;
    @Autowired SlackEventService webhook;
    @MockitoSpyBean SlackMessageSource messages;
    @MockitoSpyBean SlackOAuthClient slackOAuth;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM captured_message_manual_categories");
        jdbc.update("DELETE FROM deleted_captured_messages");
        jdbc.update("DELETE FROM captured_message_categories");
        jdbc.update("DELETE FROM captured_messages");
        jdbc.update("DELETE FROM slack_reaction_events");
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
    void revokedTokenParksWorkspaceEventsAndReinstallResumesAllOwners() throws Exception {
        Long firstUser = user();
        Long secondUser = user();
        Long installation = installation(cipher.encrypt("xoxb-old"));
        Long firstConnection = connection(firstUser, installation, "U1");
        Long secondConnection = connection(secondUser, installation, "U2");
        rule(secondConnection, "bulb", "IDEA");
        event("EV1", firstConnection, "white_check_mark", "DECISION");
        event("EV2", secondConnection, "bulb", "IDEA");
        doThrow(new CaptureSourceException("token_revoked", false, true))
                .when(messages).fetch("xoxb-old", "C1", TS);

        assertThat(coordinator.processNext()).isTrue();
        assertThat(coordinator.processNext()).isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM platform_installations WHERE id = ?", String.class,
                installation)).isEqualTo("ERROR");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM platform_connections
                WHERE installation_id = ? AND status = 'ERROR' AND error_code = 'token_revoked'
                """, Integer.class, installation)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM slack_reaction_events WHERE status = 'WAITING_CONNECTION'
                """, Integer.class)).isEqualTo(2);
        mvc.perform(get("/api/v1/platform-connections")
                        .with(jwt().jwt(token -> token.subject(firstUser.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ERROR"))
                .andExpect(jsonPath("$[0].errorCode").value("token_revoked"))
                .andExpect(jsonPath("$[0].encryptedCredential").doesNotExist());

        webhook.accept(reaction("EV3", "U2", "bulb").getBytes(StandardCharsets.UTF_8));
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV3'
                """, String.class)).isEqualTo("WAITING_CONNECTION");

        Long thirdUser = user();
        doReturn(new ConnectedWorkspace("T1", "Team", "U1", "xoxb-unrelated"))
                .when(slackOAuth).exchange("wrong-owner");
        assertThatThrownBy(() -> platforms.complete(PlatformProvider.SLACK, "wrong-owner", state(thirdUser)))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("PLATFORM_USER_ALREADY_CONNECTED"));

        doReturn(new ConnectedWorkspace("T1", "Team", "U1", "xoxb-new"))
                .when(slackOAuth).exchange("new-code");
        platforms.complete(PlatformProvider.SLACK, "new-code", state(firstUser));
        assertThat(jdbc.queryForObject("SELECT status FROM platform_installations WHERE id = ?", String.class,
                installation)).isEqualTo("CONNECTED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM platform_connections
                WHERE installation_id = ? AND status = 'CONNECTED' AND error_code IS NULL
                """, Integer.class, installation)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM slack_reaction_events WHERE status = 'PENDING'
                """, Integer.class)).isEqualTo(3);

        doReturn(SNAPSHOT).when(messages).fetch("xoxb-new", "C1", TS);
        assertThat(coordinator.processNext()).isTrue();
        assertThat(coordinator.processNext()).isTrue();
        assertThat(coordinator.processNext()).isTrue();
        assertThat(coordinator.processNext()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM captured_messages", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM slack_reaction_events WHERE status = 'CAPTURED'
                """, Integer.class)).isEqualTo(3);
    }

    @Test
    void messagePermissionAndRateLimitErrorsDoNotBreakWorkspaceConnection() {
        Long owner = user();
        Long installation = installation(cipher.encrypt("xoxb-old"));
        Long connection = connection(owner, installation, "U1");
        event("EV4", connection, "white_check_mark", "DECISION");
        doThrow(new CaptureSourceException("no_permission", false))
                .doThrow(new CaptureSourceException("ratelimited", true))
                .when(messages).fetch("xoxb-old", "C1", TS);

        assertThat(coordinator.processNext()).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV4'
                """, String.class)).isEqualTo("FAILED");
        event("EV5", connection, "white_check_mark", "DECISION");
        assertThat(coordinator.processNext()).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV5'
                """, String.class)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT status FROM platform_installations", String.class))
                .isEqualTo("CONNECTED");
        assertThat(jdbc.queryForObject("SELECT status FROM platform_connections", String.class))
                .isEqualTo("CONNECTED");
    }

    @Test
    void oldTokenFailureAfterReconnectCannotDegradeNewInstallation() {
        Long owner = user();
        String oldCredential = cipher.encrypt("xoxb-old");
        Long installation = installation(oldCredential);
        Long connection = connection(owner, installation, "U1");
        event("EV6", connection, "white_check_mark", "DECISION");
        PendingCapture claimed = inbox.claim(Instant.now()).orElseThrow();
        jdbc.update("UPDATE platform_installations SET encrypted_credential = ? WHERE id = ?",
                cipher.encrypt("xoxb-new"), installation);

        failures.record(claimed, installation, oldCredential,
                new CaptureSourceException("invalid_auth", false, true), Instant.now());
        assertThat(jdbc.queryForObject("SELECT status FROM platform_installations", String.class))
                .isEqualTo("CONNECTED");
        assertThat(jdbc.queryForObject("SELECT status FROM platform_connections", String.class))
                .isEqualTo("CONNECTED");
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV6'
                """, String.class)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("""
                SELECT last_error FROM slack_reaction_events WHERE slack_event_id = 'EV6'
                """, String.class)).isEqualTo("STALE_CREDENTIAL");
    }

    @Test
    void disconnectDuringErrorDiscardsOnlyThatUsersWaitingEvents() {
        Long firstUser = user();
        Long secondUser = user();
        Long installation = installation(cipher.encrypt("xoxb-old"));
        Long firstConnection = connection(firstUser, installation, "U1");
        Long secondConnection = connection(secondUser, installation, "U2");
        event("EV7", firstConnection, "white_check_mark", "DECISION");
        event("EV8", secondConnection, "white_check_mark", "DECISION");
        doThrow(new CaptureSourceException("invalid_auth", false, true))
                .when(messages).fetch("xoxb-old", "C1", TS);
        assertThat(coordinator.processNext()).isTrue();

        platforms.disconnect(firstUser, firstConnection);
        assertThat(jdbc.queryForObject("SELECT status FROM platform_installations", String.class))
                .isEqualTo("ERROR");
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV7'
                """, String.class)).isEqualTo("IGNORED");
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV8'
                """, String.class)).isEqualTo("WAITING_CONNECTION");

        doReturn(new ConnectedWorkspace("T1", "Team", "U2", "xoxb-new"))
                .when(slackOAuth).exchange("recover-second");
        platforms.complete(PlatformProvider.SLACK, "recover-second", state(secondUser));
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV7'
                """, String.class)).isEqualTo("IGNORED");
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV8'
                """, String.class)).isEqualTo("PENDING");
    }

    @Test
    void eventObservedDuringRecoveryIsRetriedInsteadOfBeingStranded() {
        Long owner = user();
        Long installation = installation(cipher.encrypt("xoxb-old"));
        Long connection = connection(owner, installation, "U1");
        event("EV9", connection, "white_check_mark", "DECISION");
        PendingCapture claimed = inbox.claim(Instant.now()).orElseThrow();

        failures.deferForConnection(claimed, installation, Instant.now());
        assertThat(jdbc.queryForObject("""
                SELECT status FROM slack_reaction_events WHERE slack_event_id = 'EV9'
                """, String.class)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("""
                SELECT attempts FROM slack_reaction_events WHERE slack_event_id = 'EV9'
                """, Integer.class)).isZero();
    }

    private Long user() {
        return jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES ('ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class);
    }

    private Long installation(String encryptedCredential) {
        return jdbc.queryForObject("""
                INSERT INTO platform_installations
                    (provider, external_workspace_id, external_workspace_name, encrypted_credential,
                     status, connected_at)
                VALUES ('SLACK', 'T1', 'Team', ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, encryptedCredential);
    }

    private Long connection(Long owner, Long installation, String actor) {
        return jdbc.queryForObject("""
                INSERT INTO platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (?, 'SLACK', 'T1', 'Team', ?, ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, owner, actor, installation);
    }

    private void rule(Long connection, String emoji, String category) {
        jdbc.update("""
                INSERT INTO reaction_rules (connection_id, emoji, category, created_at, updated_at)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, connection, emoji, category);
    }

    private void event(String id, Long connection, String emoji, String category) {
        String actor = jdbc.queryForObject("SELECT external_user_id FROM platform_connections WHERE id = ?",
                String.class, connection);
        jdbc.update("""
                INSERT INTO slack_reaction_events
                    (slack_event_id, workspace_id, actor_user_id, reaction, channel_id,
                     message_ts, connection_id, category, status, received_at)
                VALUES (?, 'T1', ?, ?, 'C1', ?, ?, ?, 'PENDING', CURRENT_TIMESTAMP)
                """, id, actor, emoji, TS, connection, category);
    }

    private String reaction(String id, String actor, String emoji) {
        return """
                {"type":"event_callback","event_id":"%s","team_id":"T1",
                 "event":{"type":"reaction_added","user":"%s","reaction":"%s",
                          "item":{"type":"message","channel":"C1","ts":"%s"}}}
                """.formatted(id, actor, emoji, TS);
    }

    private String state(Long userId) {
        URI uri = platforms.begin(userId, PlatformProvider.SLACK);
        return UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst("state");
    }
}
