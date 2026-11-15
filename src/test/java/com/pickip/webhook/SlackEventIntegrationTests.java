package com.pickip.webhook;

import com.pickip.TestcontainersConfiguration;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionEvent;
import com.pickip.reaction.service.ReactionEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SlackEventIntegrationTests {
    private static final String ENDPOINT = "/api/v1/webhooks/slack/events";
    private static final String SECRET = "test-slack-signing-secret";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ReactionEventService reactions;

    @BeforeEach
    void clean() {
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
    void signedChallengeIsReturnedButInvalidSignaturesAreRejected() throws Exception {
        String challenge = """
                {"type":"url_verification","challenge":"verify-me"}
                """;
        signed(challenge, Instant.now().getEpochSecond())
                .andExpect(status().isOk())
                .andExpect(content().string("verify-me"));

        mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(challenge)
                        .header("X-Slack-Request-Timestamp", Instant.now().getEpochSecond())
                        .header("X-Slack-Signature", "v0=" + "0".repeat(64)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SLACK_SIGNATURE"));
        signed(challenge, Instant.now().minusSeconds(301).getEpochSecond())
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events", Integer.class)).isZero();
    }

    @Test
    void matchedReactionIsQueuedOnceWithCategorySnapshotAndActorOwnership() throws Exception {
        Long owner = user();
        Long connection = connection(owner, "T1", "U-ACTOR", "CONNECTED");
        rule(connection, "white_check_mark", "DECISION");
        String first = reaction("Ev1", "T1", "U-ACTOR", "white_check_mark", "message");

        signed(first, Instant.now().getEpochSecond()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'Ev1'", String.class))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT connection_id FROM reaction_events WHERE external_event_id = 'Ev1'", Long.class))
                .isEqualTo(connection);
        assertThat(jdbc.queryForObject("SELECT category FROM reaction_events WHERE external_event_id = 'Ev1'", String.class))
                .isEqualTo("DECISION");

        jdbc.update("UPDATE reaction_rules SET category = 'IDEA' WHERE connection_id = ?", connection);
        signed(first, Instant.now().getEpochSecond()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT category FROM reaction_events WHERE external_event_id = 'Ev1'", String.class))
                .isEqualTo("DECISION");

        signed(reaction("Ev2", "T1", "U-ACTOR", "white_check_mark", "message"),
                Instant.now().getEpochSecond()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT category FROM reaction_events WHERE external_event_id = 'Ev2'", String.class))
                .isEqualTo("IDEA");
    }

    @Test
    void unmatchedReactionIsIgnoredPermanentlyEvenAfterRuleIsAdded() throws Exception {
        Long owner = user();
        Long connection = connection(owner, "T1", "U-ACTOR", "CONNECTED");
        String unknown = reaction("Ev3", "T1", "U-ACTOR", "bulb", "message");
        signed(unknown, Instant.now().getEpochSecond()).andExpect(status().isOk());
        rule(connection, "bulb", "IDEA");
        signed(unknown, Instant.now().getEpochSecond()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'Ev3'", String.class))
                .isEqualTo("IGNORED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events", Integer.class)).isEqualTo(1);

        signed(reaction("Ev4", "T1", "SOMEONE-ELSE", "bulb", "message"),
                Instant.now().getEpochSecond()).andExpect(status().isOk());
        signed(reaction("Ev5", "T1", "U-ACTOR", "bulb", "file"),
                Instant.now().getEpochSecond()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events WHERE status = 'PENDING'", Integer.class))
                .isZero();
    }

    @Test
    void disconnectedConnectionDoesNotQueueReaction() throws Exception {
        Long owner = user();
        Long connection = connection(owner, "T1", "U-ACTOR", "DISCONNECTED");
        rule(connection, "bulb", "IDEA");
        signed(reaction("Ev6", "T1", "U-ACTOR", "bulb", "message"),
                Instant.now().getEpochSecond()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'Ev6'", String.class))
                .isEqualTo("IGNORED");
    }

    @Test
    void directAndGroupMessagesAreNeverQueued() throws Exception {
        Long owner = user();
        Long connection = connection(owner, "T1", "U-ACTOR", "CONNECTED");
        rule(connection, "bulb", "IDEA");
        String direct = reaction("Ev-DM", "T1", "U-ACTOR", "bulb", "message")
                .replace("\"channel\":\"C1\"", "\"channel\":\"D1\",\"channel_type\":\"im\"");
        String group = reaction("Ev-MPIM", "T1", "U-ACTOR", "bulb", "message")
                .replace("\"channel\":\"C1\"", "\"channel\":\"G1\",\"channel_type\":\"mpim\"");

        signed(direct, Instant.now().getEpochSecond()).andExpect(status().isOk());
        signed(group, Instant.now().getEpochSecond()).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events WHERE status = 'PENDING'", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reaction_events", Integer.class)).isZero();
    }

    @Test
    void equalExternalEventIdsFromDifferentProvidersAreIndependent() throws Exception {
        Long owner = user();
        Long slackConnection = connection(owner, "W1", "ACTOR", "CONNECTED");
        Long discordConnection = connection(owner, "W1", "ACTOR", "CONNECTED", "DISCORD");
        rule(slackConnection, "bulb", "IDEA");
        rule(discordConnection, "bulb", "BOOKMARK");

        signed(reaction("shared-id", "W1", "ACTOR", "bulb", "message"),
                Instant.now().getEpochSecond()).andExpect(status().isOk());
        ReactionEvent discord = new ReactionEvent(PlatformProvider.DISCORD, "shared-id",
                "W1", "ACTOR", "bulb", "C1", "1234567890.123456", true);
        reactions.accept(discord);
        reactions.accept(discord);

        assertThat(jdbc.queryForList("""
                SELECT provider || ':' || category FROM reaction_events
                WHERE external_event_id = 'shared-id' ORDER BY provider DESC
                """, String.class)).containsExactly("SLACK:IDEA", "DISCORD:BOOKMARK");
    }

    @Test
    void inboxUsesIdentityAndNoPhysicalForeignKey() {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'reaction_events'
                  AND column_name = 'id' AND data_type = 'bigint' AND is_identity = 'YES'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_schema = 'public' AND table_name = 'reaction_events'
                  AND constraint_type = 'FOREIGN KEY'
                """, Integer.class)).isZero();
    }

    private org.springframework.test.web.servlet.ResultActions signed(String body, long timestamp) throws Exception {
        return mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Slack-Request-Timestamp", timestamp)
                .header("X-Slack-Signature", signature(body, timestamp)));
    }

    private String signature(String body, long timestamp) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal(("v0:" + timestamp + ":" + body).getBytes(StandardCharsets.UTF_8));
        return "v0=" + HexFormat.of().formatHex(digest);
    }

    private String reaction(String eventId, String team, String actor, String emoji, String itemType) {
        return """
                {"type":"event_callback","event_id":"%s","team_id":"%s",
                 "authorizations":[{"user_id":"U-SOME-OTHER-VIEWER"}],
                 "event":{"type":"reaction_added","user":"%s","reaction":"%s",
                          "item":{"type":"%s","channel":"C1","ts":"1234567890.123456"}}}
                """.formatted(eventId, team, actor, emoji, itemType);
    }

    private Long user() {
        return jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES ('ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class);
    }

    private Long connection(Long owner, String workspace, String actor, String status) {
        return connection(owner, workspace, actor, status, "SLACK");
    }

    private Long connection(Long owner, String workspace, String actor, String status, String provider) {
        Long installation = jdbc.queryForObject("""
                INSERT INTO platform_installations
                    (provider, external_workspace_id, external_workspace_name, encrypted_credential, status, connected_at)
                VALUES (?, ?, 'Team', 'encrypted', 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, provider, workspace);
        return jdbc.queryForObject("""
                INSERT INTO platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (?, ?, ?, 'Team', ?, ?, ?, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, owner, provider, workspace, actor, installation, status);
    }

    private void rule(Long connection, String emoji, String category) {
        jdbc.update("""
                INSERT INTO reaction_rules (connection_id, emoji, category, created_at, updated_at)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, connection, emoji, category);
    }
}
