package com.pickip.capture;

import com.pickip.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CapturedMessageQueryIntegrationTests {
    private static final Instant TEN = Instant.parse("2026-11-07T10:00:00Z");
    private static final Instant ELEVEN = Instant.parse("2026-11-07T11:00:00Z");
    private static final Instant TWELVE = Instant.parse("2026-11-07T12:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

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
    void listsLatestFirstWithStableCursorAcrossEqualTimestamps() throws Exception {
        Long owner = user("ACTIVE");
        Long first = message(owner, "SLACK", "1000.000001", TEN);
        Long second = message(owner, "SLACK", "1000.000002", ELEVEN);
        Long third = message(owner, "SLACK", "1000.000003", ELEVEN);
        Long fourth = message(owner, "DISCORD", "1000.000004", TWELVE);
        message(user("ACTIVE"), "SLACK", "1000.000005", TWELVE.plusSeconds(60));
        category(first, "DECISION", "white_check_mark");
        category(second, "IDEA", "bulb");
        category(second, "BOOKMARK", "pushpin");
        category(third, "DECISION", "white_check_mark");
        category(fourth, "ISSUE", "bug");

        mvc.perform(get("/api/v1/messages"))
                .andExpect(status().isUnauthorized());
        JsonNode firstPage = body(mvc.perform(get("/api/v1/messages").param("size", "2")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andReturn());
        assertThat(firstPage.path("items").size()).isEqualTo(2);
        assertThat(firstPage.path("items").get(0).path("id").longValue()).isEqualTo(fourth);
        assertThat(firstPage.path("items").get(0).path("messageId").textValue()).isEqualTo("1000.000004");
        assertThat(firstPage.path("items").get(0).path("messageTs").textValue()).isEqualTo("1000.000004");
        assertThat(firstPage.path("items").get(1).path("id").longValue()).isEqualTo(third);
        String cursor = firstPage.path("nextCursor").textValue();
        assertThat(cursor).isNotBlank();

        JsonNode secondPage = body(mvc.perform(get("/api/v1/messages")
                        .param("size", "2").param("cursor", cursor)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andReturn());
        assertThat(secondPage.path("items").get(0).path("id").longValue()).isEqualTo(second);
        assertThat(secondPage.path("items").get(1).path("id").longValue()).isEqualTo(first);
        assertThat(secondPage.path("nextCursor").isNull()).isTrue();
    }

    @Test
    void cursorBelongsToOriginalUserAndFilters() throws Exception {
        Long owner = user("ACTIVE");
        Long other = user("ACTIVE");
        Long older = message(owner, "SLACK", "5000.000001", TEN);
        Long newer = message(owner, "SLACK", "5000.000002", ELEVEN);
        category(older, "DECISION", "white_check_mark");
        category(newer, "DECISION", "white_check_mark");
        JsonNode page = body(mvc.perform(get("/api/v1/messages")
                        .param("category", "decision").param("provider", "slack").param("size", "1")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andReturn());
        String cursor = page.path("nextCursor").textValue();
        assertThat(cursor).isNotBlank();

        mvc.perform(get("/api/v1/messages").param("cursor", cursor)
                        .param("category", "DECISION").param("provider", "SLACK")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(older));
        mvc.perform(get("/api/v1/messages").param("cursor", cursor)
                        .param("category", "IDEA").param("provider", "SLACK")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_MESSAGE_CURSOR"));
        mvc.perform(get("/api/v1/messages").param("cursor", cursor)
                        .param("category", "DECISION").param("provider", "DISCORD")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_MESSAGE_CURSOR"));
        mvc.perform(get("/api/v1/messages").param("cursor", cursor)
                        .param("category", "DECISION").param("provider", "SLACK")
                        .with(jwt().jwt(token -> token.subject(other.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_MESSAGE_CURSOR"));
        String legacy = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("2026-11-07T11:00:00Z|" + newer).getBytes(StandardCharsets.UTF_8));
        mvc.perform(get("/api/v1/messages").param("cursor", legacy)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_MESSAGE_CURSOR"));
    }

    @Test
    void filtersByCategoryAndProviderWithoutDuplicatingMultiCategoryMessages() throws Exception {
        Long owner = user("ACTIVE");
        Long matching = message(owner, "SLACK", "2000.000001", TEN);
        Long other = message(owner, "DISCORD", "2000.000002", ELEVEN);
        category(matching, "DECISION", "white_check_mark");
        category(matching, "BOOKMARK", "pushpin");
        category(other, "DECISION", "white_check_mark");

        JsonNode filtered = body(mvc.perform(get("/api/v1/messages")
                        .param("category", "decision").param("provider", "slack")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andReturn());
        assertThat(filtered.path("items").size()).isEqualTo(1);
        assertThat(filtered.path("items").get(0).path("id").longValue()).isEqualTo(matching);
        assertThat(filtered.path("items").get(0).path("categories").size()).isEqualTo(2);
        assertThat(filtered.path("items").get(0).path("workspaceName").textValue()).isEqualTo("Team");
    }

    @Test
    void detailIncludesSnapshotAndNeverRevealsAnotherUsersMessage() throws Exception {
        Long owner = user("ACTIVE");
        Long other = user("ACTIVE");
        Long id = message(owner, "SLACK", "3000.000001", TEN);
        category(id, "BOOKMARK", "pushpin");
        category(id, "IDEA", "bulb");

        mvc.perform(get("/api/v1/messages/{id}", id)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messageText").value("message 3000.000001"))
                .andExpect(jsonPath("$.messageId").value("3000.000001"))
                .andExpect(jsonPath("$.workspaceName").value("Team"))
                .andExpect(jsonPath("$.permalink").value("https://example.slack.com/message"))
                .andExpect(jsonPath("$.categories[0].category").value("BOOKMARK"))
                .andExpect(jsonPath("$.categories[1].category").value("IDEA"));
        mvc.perform(get("/api/v1/messages/{id}", id)
                        .with(jwt().jwt(token -> token.subject(other.toString()))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MESSAGE_NOT_FOUND"));
        mvc.perform(get("/api/v1/messages/{id}", id + 999)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidFiltersCursorAndPageSize() throws Exception {
        Long owner = user("ACTIVE");
        mvc.perform(get("/api/v1/messages").param("category", "OTHER")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CATEGORY"));
        mvc.perform(get("/api/v1/messages").param("provider", "OTHER")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PROVIDER"));
        mvc.perform(get("/api/v1/messages").param("cursor", "not-a-cursor")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_MESSAGE_CURSOR"));
        mvc.perform(get("/api/v1/messages").param("size", "101")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PAGE_SIZE"));
    }

    @Test
    void blockedUserCannotReadPreservedSnapshots() throws Exception {
        Long blocked = user("BLOCKED");
        message(blocked, "SLACK", "4000.000001", TEN);
        mvc.perform(get("/api/v1/messages")
                        .with(jwt().jwt(token -> token.subject(blocked.toString()))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("USER_NOT_ACTIVE"));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    private Long user(String status) {
        return jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES (?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, status);
    }

    private Long message(Long userId, String provider, String messageTs, Instant capturedAt) {
        return jdbc.queryForObject("""
                INSERT INTO captured_messages
                    (user_id, connection_id, provider, workspace_id, workspace_name, channel_id,
                     channel_name, message_ts, message_text, author_id, author_name, permalink,
                     message_created_at, captured_at)
                VALUES (?, 999, ?, 'T1', 'Team', 'C1', 'general', ?, ?, 'U-AUTHOR', 'Author',
                        'https://example.slack.com/message', ?, ?)
                RETURNING id
                """, Long.class, userId, provider, messageTs, "message " + messageTs,
                atUtc(capturedAt.minusSeconds(3600)), atUtc(capturedAt));
    }

    private void category(Long messageId, String name, String emoji) {
        jdbc.update("""
                INSERT INTO captured_message_categories
                    (captured_message_id, category, trigger_emoji, created_at)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP)
                """, messageId, name, emoji);
    }

    private OffsetDateTime atUtc(Instant instant) { return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC); }
}
