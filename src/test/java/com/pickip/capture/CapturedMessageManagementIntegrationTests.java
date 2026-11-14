package com.pickip.capture;

import com.pickip.TestcontainersConfiguration;
import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.domain.PendingCapture;
import com.pickip.capture.repository.CaptureInboxRepository;
import com.pickip.capture.service.CaptureCoordinator;
import com.pickip.capture.service.CapturePersistenceService;
import com.pickip.capture.source.slack.SlackMessageSource;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.service.CredentialCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CapturedMessageManagementIntegrationTests {
    private static final String TS = "1234567890.123456";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CredentialCipher cipher;
    @Autowired CaptureCoordinator coordinator;
    @Autowired CaptureInboxRepository inbox;
    @Autowired CapturePersistenceService persistence;
    @MockitoSpyBean SlackMessageSource source;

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
    void manualCategoriesDriveFilteringWhileOriginalReactionHistoryRemains() throws Exception {
        Long owner = user("ACTIVE");
        Long message = message(owner, 999L, TS);
        category(message, "DECISION", "white_check_mark");
        category(message, "BOOKMARK", "pushpin");

        mvc.perform(put("/api/v1/messages/{id}/categories", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categories\":[\"IDEA\",\"ISSUE\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoriesCustomized").value(true))
                .andExpect(jsonPath("$.categories.length()").value(2))
                .andExpect(jsonPath("$.categories[0].category").value("IDEA"))
                .andExpect(jsonPath("$.categories[0].triggerEmoji").isEmpty())
                .andExpect(jsonPath("$.captureTriggers.length()").value(2));
        mvc.perform(get("/api/v1/messages").param("category", "DECISION")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get("/api/v1/messages").param("category", "IDEA")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(message));

        category(message, "DECISION", "heavy_check_mark");
        mvc.perform(get("/api/v1/messages/{id}", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.length()").value(2))
                .andExpect(jsonPath("$.captureTriggers.length()").value(3));

        mvc.perform(delete("/api/v1/messages/{id}/categories", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoriesCustomized").value(false))
                .andExpect(jsonPath("$.categories.length()").value(3));
        mvc.perform(get("/api/v1/messages").param("category", "DECISION")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(message));
    }

    @Test
    void emptyOverrideClearsEffectiveCategoriesAndDuplicateValuesAreRejected() throws Exception {
        Long owner = user("ACTIVE");
        Long message = message(owner, 999L, TS);
        category(message, "DECISION", "white_check_mark");

        mvc.perform(put("/api/v1/messages/{id}/categories", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categories\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoriesCustomized").value(true))
                .andExpect(jsonPath("$.categories.length()").value(0))
                .andExpect(jsonPath("$.captureTriggers[0].triggerEmoji").value("white_check_mark"));
        mvc.perform(get("/api/v1/messages").param("category", "DECISION")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));

        mvc.perform(put("/api/v1/messages/{id}/categories", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categories\":[\"IDEA\",\"IDEA\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CATEGORIES"));
        mvc.perform(put("/api/v1/messages/{id}/categories", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM captured_message_manual_categories WHERE captured_message_id = ?
                """, Integer.class, message)).isZero();
    }

    @Test
    void otherUsersCannotEditOrDeleteAndBlockedUserCannotManage() throws Exception {
        Long owner = user("ACTIVE");
        Long other = user("ACTIVE");
        Long blocked = user("BLOCKED");
        Long message = message(owner, 999L, TS);
        category(message, "DECISION", "white_check_mark");

        mvc.perform(put("/api/v1/messages/{id}/categories", message)
                        .with(jwt().jwt(token -> token.subject(other.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categories\":[\"IDEA\"]}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MESSAGE_NOT_FOUND"));
        mvc.perform(delete("/api/v1/messages/{id}", message)
                        .with(jwt().jwt(token -> token.subject(other.toString()))))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/messages/{id}/categories", message)
                        .with(jwt().jwt(token -> token.subject(other.toString()))))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/messages/{id}", message))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/messages/{id}", message)
                        .with(jwt().jwt(token -> token.subject(blocked.toString()))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("USER_NOT_ACTIVE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM captured_messages", Integer.class)).isEqualTo(1);
    }

    @Test
    void deletionErasesSnapshotCancelsQueueAndPreventsResurrection() throws Exception {
        Long owner = user("ACTIVE");
        Long connection = connection(owner);
        Long message = message(owner, connection, TS);
        category(message, "DECISION", "white_check_mark");
        mvc.perform(put("/api/v1/messages/{id}/categories", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categories\":[\"IDEA\"]}"))
                .andExpect(status().isOk());
        event("EV-PENDING", connection, TS, "PENDING", null);
        event("EV-WAITING", connection, TS, "WAITING_CONNECTION", null);
        event("EV-CAPTURED", connection, TS, "CAPTURED", message);
        event("EV-INFLIGHT", connection, TS, "PENDING", null);
        PendingCapture inFlight = inbox.claim(Instant.now()).orElseThrow();
        assertThat(inFlight.eventId()).isNotNull();

        mvc.perform(delete("/api/v1/messages/{id}", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM captured_messages", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM captured_message_categories", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM captured_message_manual_categories", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM deleted_captured_messages", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM reaction_events
                WHERE status = 'IGNORED' AND external_event_id IN ('EV-PENDING', 'EV-WAITING', 'EV-INFLIGHT')
                """, Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
                SELECT captured_message_id FROM reaction_events WHERE external_event_id = 'EV-CAPTURED'
                """, Long.class)).isNull();

        persistence.capture(inFlight, owner, PlatformProvider.SLACK, "Team",
                new MessageSnapshot("late body", "U1", "Author", "general", null, Instant.now()), Instant.now());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM captured_messages", Integer.class)).isZero();

        event("EV-LATER", connection, TS, "PENDING", null);
        assertThat(coordinator.processNext()).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT status FROM reaction_events WHERE external_event_id = 'EV-LATER'
                """, String.class)).isEqualTo("IGNORED");
        verifyNoInteractions(source);
        mvc.perform(get("/api/v1/messages/{id}", message)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletingOneUsersCopyPreservesAnotherUsersCopyOfTheSameSource() throws Exception {
        Long first = user("ACTIVE");
        Long second = user("ACTIVE");
        Long firstMessage = message(first, 111L, TS);
        Long secondMessage = message(second, 222L, TS);
        category(firstMessage, "DECISION", "white_check_mark");
        category(secondMessage, "BOOKMARK", "pushpin");

        mvc.perform(delete("/api/v1/messages/{id}", firstMessage)
                        .with(jwt().jwt(token -> token.subject(first.toString()))))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/messages/{id}", secondMessage)
                        .with(jwt().jwt(token -> token.subject(second.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[0].category").value("BOOKMARK"));
        assertThat(jdbc.queryForObject("""
                SELECT user_id FROM deleted_captured_messages
                """, Long.class)).isEqualTo(first);
    }

    @Test
    void managementTablesUseIdentityWithoutPhysicalForeignKeys() {
        for (String table : new String[]{"captured_message_manual_categories", "deleted_captured_messages"}) {
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name = ?
                      AND column_name = 'id' AND data_type = 'bigint' AND is_identity = 'YES'
                    """, Integer.class, table)).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_schema = 'public'
                  AND table_name IN ('captured_message_manual_categories', 'deleted_captured_messages')
                  AND constraint_type = 'FOREIGN KEY'
                """, Integer.class)).isZero();
    }

    private Long user(String status) {
        return jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES (?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, status);
    }

    private Long connection(Long owner) {
        Long installation = jdbc.queryForObject("""
                INSERT INTO platform_installations
                    (provider, external_workspace_id, external_workspace_name, encrypted_credential, status, connected_at)
                VALUES ('SLACK', 'T1', 'Team', ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, cipher.encrypt("xoxb-test-token"));
        return jdbc.queryForObject("""
                INSERT INTO platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (?, 'SLACK', 'T1', 'Team', 'U-ACTOR', ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, owner, installation);
    }

    private Long message(Long owner, Long connection, String ts) {
        return jdbc.queryForObject("""
                INSERT INTO captured_messages
                    (user_id, connection_id, provider, workspace_id, workspace_name,
                     channel_id, channel_name, message_ts, message_text, message_created_at, captured_at)
                VALUES (?, ?, 'SLACK', 'T1', 'Team', 'C1', 'general', ?, 'saved body',
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, owner, connection, ts);
    }

    private void category(Long message, String name, String emoji) {
        jdbc.update("""
                INSERT INTO captured_message_categories
                    (captured_message_id, category, trigger_emoji, created_at)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP)
                """, message, name, emoji);
    }

    private void event(String id, Long connection, String ts, String status, Long capturedMessageId) {
        jdbc.update("""
                INSERT INTO reaction_events
                    (provider, external_event_id, workspace_id, actor_user_id, reaction, channel_id,
                     message_ts, connection_id, category, status, received_at, captured_message_id)
                VALUES ('SLACK', ?, 'T1', 'U-ACTOR', 'white_check_mark', 'C1', ?, ?, 'DECISION', ?,
                        CURRENT_TIMESTAMP, ?)
                """, id, ts, connection, status, capturedMessageId);
    }
}
