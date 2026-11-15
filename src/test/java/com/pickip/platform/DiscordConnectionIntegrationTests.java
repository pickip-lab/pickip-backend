package com.pickip.platform;

import com.pickip.TestcontainersConfiguration;
import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.oauth.discord.DiscordOAuthClient;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DiscordConnectionIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean DiscordOAuthClient discord;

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
    void connectsVerifiedGuildWithoutExposingBotCredential() throws Exception {
        Long owner = user();
        mvc.perform(get("/api/v1/platform-connections/discord/authorize"))
                .andExpect(status().isUnauthorized());
        String authorize = mvc.perform(get("/api/v1/platform-connections/discord/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        assertThat(authorize).startsWith("https://discord.com/oauth2/authorize");
        String state = query(authorize, "state");

        mvc.perform(get("/api/v1/platform-connections/discord/callback")
                        .param("code", "valid-code").param("state", state)
                        .param("iss", "https://attacker.example"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_DISCORD_ISSUER"));

        doReturn(new ConnectedWorkspace("123", "Team", "456", "bot-secret"))
                .when(discord).exchange("valid-code");
        String location = mvc.perform(get("/api/v1/platform-connections/discord/callback")
                        .param("code", "valid-code").param("state", state)
                        .param("iss", "https://discord.com"))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        assertThat(location).startsWith("pickip://platform/callback?provider=discord&connectionId=")
                .doesNotContain("bot-secret");
        Long connectionId = Long.valueOf(query(location, "connectionId"));

        mvc.perform(get("/api/v1/platform-connections")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].provider").value("DISCORD"))
                .andExpect(jsonPath("$[0].workspaceId").value("123"))
                .andExpect(jsonPath("$[0].status").value("CONNECTED"))
                .andExpect(jsonPath("$[0].encryptedCredential").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class))
                .isNotEqualTo("bot-secret").isNotBlank();

        mvc.perform(get("/api/v1/platform-connections/discord/callback")
                        .param("code", "valid-code").param("state", state)
                        .param("iss", "https://discord.com"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/platform-connections/{id}", connectionId)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class))
                .isEmpty();
    }

    private Long user() {
        return jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES ('ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id
                """, Long.class);
    }

    private String query(String uri, String name) {
        return UriComponentsBuilder.fromUriString(uri).build().getQueryParams().getFirst(name);
    }
}
