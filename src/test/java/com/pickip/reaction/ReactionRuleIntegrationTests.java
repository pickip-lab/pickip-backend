package com.pickip.reaction;

import com.jayway.jsonpath.JsonPath;
import com.pickip.TestcontainersConfiguration;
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
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ReactionRuleIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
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
    void ownerCanCreateUpdateListAndDeleteRules() throws Exception {
        Long owner = user();
        Long connection = connection(owner, "T1", "U1");
        String path = path(connection);

        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        MvcResult created = mvc.perform(post(path).with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emoji":"white_check_mark","category":"DECISION"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.emoji").value("white_check_mark"))
                .andReturn();
        Long ruleId = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
        assertThat(created.getResponse().getHeader("Location")).endsWith(path + "/" + ruleId);

        mvc.perform(get(path).with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").value("DECISION"));

        mvc.perform(put(path + "/" + ruleId).with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emoji":"bulb","category":"IDEA"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emoji").value("bulb"))
                .andExpect(jsonPath("$.category").value("IDEA"));

        mvc.perform(delete(path + "/" + ruleId).with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isNoContent());
        mvc.perform(get(path).with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete(path + "/" + ruleId).with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isNotFound());
    }

    @Test
    void ruleOwnershipAndEmojiUniquenessAreConnectionScoped() throws Exception {
        Long owner = user();
        Long other = user();
        Long firstConnection = connection(owner, "T1", "U1");
        Long secondConnection = connection(owner, "T2", "U1");
        String firstPath = path(firstConnection);
        Long firstRule = create(owner, firstConnection, "thumbsup", "BOOKMARK");

        mvc.perform(get(firstPath).with(jwt().jwt(token -> token.subject(other.toString()))))
                .andExpect(status().isNotFound());
        mvc.perform(put(firstPath + "/" + firstRule)
                        .with(jwt().jwt(token -> token.subject(other.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emoji":"bulb","category":"IDEA"}
                                """))
                .andExpect(status().isNotFound());
        mvc.perform(delete(firstPath + "/" + firstRule)
                        .with(jwt().jwt(token -> token.subject(other.toString()))))
                .andExpect(status().isNotFound());

        mvc.perform(post(firstPath).with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emoji":"thumbsup","category":"DECISION"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_REACTION_RULE"));

        create(owner, secondConnection, "thumbsup", "IDEA");
        Long secondRule = create(owner, firstConnection, "bulb", "IDEA");
        mvc.perform(put(firstPath + "/" + secondRule)
                        .with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emoji":"thumbsup","category":"ISSUE"}
                                """))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT category FROM reaction_rules WHERE id = ?", String.class, secondRule))
                .isEqualTo("IDEA");
    }

    @Test
    void invalidEmojiIsRejectedAndRulesSurviveDisconnect() throws Exception {
        Long owner = user();
        Long connection = connection(owner, "T1", "U1");
        String path = path(connection);
        mvc.perform(post(path).with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emoji":"✅","category":"DECISION"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REACTION_EMOJI"));
        create(owner, connection, "thumbsup::skin-tone-2", "DECISION");
        jdbc.update("UPDATE platform_connections SET status = 'DISCONNECTED', disconnected_at = CURRENT_TIMESTAMP WHERE id = ?", connection);
        mvc.perform(get(path).with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(jsonPath("$[0].emoji").value("thumbsup::skin-tone-2"));
    }

    @Test
    void mattermostRuleAcceptsEmojiNameAndRejectsUnicode() throws Exception {
        Long owner = user();
        Long installation = jdbc.queryForObject("""
                INSERT INTO platform_installations
                    (provider, external_workspace_id, external_workspace_name, encrypted_credential, status, connected_at)
                VALUES ('MATTERMOST', 'http://localhost:8065', 'Server', 'test-credential',
                        'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class);
        Long connection = jdbc.queryForObject("""
                INSERT INTO platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (?, 'MATTERMOST', 'http://localhost:8065', 'Server',
                        'aaaaaaaaaaaaaaaaaaaaaaaaaa', ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, owner, installation);
        create(owner, connection, "white_check_mark", "DECISION");
        mvc.perform(post(path(connection)).with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emoji":"✅","category":"IDEA"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REACTION_EMOJI"));
    }

    @Test
    void schemaUsesIdentityAndNoForeignKey() {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'reaction_rules'
                  AND column_name = 'id' AND data_type = 'bigint' AND is_identity = 'YES'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_schema = 'public' AND table_name = 'reaction_rules'
                  AND constraint_type = 'FOREIGN KEY'
                """, Integer.class)).isZero();
    }

    private Long create(Long owner, Long connection, String emoji, String category) throws Exception {
        MvcResult result = mvc.perform(post(path(connection)).with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emoji\":\"%s\",\"category\":\"%s\"}".formatted(emoji, category)))
                .andExpect(status().isCreated()).andReturn();
        return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.id")).longValue();
    }

    private Long user() {
        return jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES ('ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class);
    }

    private Long connection(Long owner, String workspace, String slackUser) {
        Long installation = jdbc.queryForObject("""
                INSERT INTO platform_installations
                    (provider, external_workspace_id, external_workspace_name, encrypted_credential, status, connected_at)
                VALUES ('SLACK', ?, 'Team', 'test-credential', 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, workspace);
        return jdbc.queryForObject("""
                INSERT INTO platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (?, 'SLACK', ?, 'Team', ?, ?, 'CONNECTED', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, owner, workspace, slackUser, installation);
    }

    private String path(Long connection) {
        return "/api/v1/platform-connections/" + connection + "/reaction-rules";
    }
}
