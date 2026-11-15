package com.pickip.platform;

import com.pickip.TestcontainersConfiguration;
import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.oauth.mattermost.MattermostOAuthClient;
import com.pickip.platform.service.CredentialCipher;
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
class MattermostConnectionIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CredentialCipher cipher;
    @MockitoSpyBean MattermostOAuthClient mattermost;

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
    void connectsUsersToOneInstallationAndClearsCredentialOnlyAfterLastDisconnect() throws Exception {
        Long first = user();
        Long second = user();
        mvc.perform(get("/api/v1/platform-connections/mattermost/authorize"))
                .andExpect(status().isUnauthorized());

        Long firstConnection = connect(first, "user-one", "code-one");
        Long secondConnection = connect(second, "user-two", "code-two");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_installations", Integer.class)).isEqualTo(1);
        String encrypted = jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class);
        assertThat(encrypted).isNotEqualTo("bot-secret").isNotBlank();
        assertThat(cipher.decrypt(encrypted)).isEqualTo("bot-secret");

        mvc.perform(get("/api/v1/platform-connections")
                        .with(jwt().jwt(token -> token.subject(first.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].provider").value("MATTERMOST"))
                .andExpect(jsonPath("$[0].workspaceId").value("http://localhost:8065"))
                .andExpect(jsonPath("$[0].encryptedCredential").doesNotExist());

        mvc.perform(delete("/api/v1/platform-connections/{id}", firstConnection)
                        .with(jwt().jwt(token -> token.subject(first.toString()))))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class))
                .isNotBlank();
        mvc.perform(delete("/api/v1/platform-connections/{id}", secondConnection)
                        .with(jwt().jwt(token -> token.subject(second.toString()))))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class))
                .isEmpty();
    }

    @Test
    void rejectsSameMattermostUserOwnedByAnotherAccount() throws Exception {
        Long first = user();
        Long second = user();
        connect(first, "same-user", "code-one");
        String authorize = authorize(second);
        String state = query(authorize, "state");
        doReturn(new ConnectedWorkspace("http://localhost:8065", "localhost", "same-user", "bot-secret"))
                .when(mattermost).exchange("code-two");

        mvc.perform(get("/api/v1/platform-connections/mattermost/callback")
                        .param("code", "code-two").param("state", state))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLATFORM_USER_ALREADY_CONNECTED"));
    }

    private Long connect(Long owner, String externalUserId, String code) throws Exception {
        String state = query(authorize(owner), "state");
        doReturn(new ConnectedWorkspace("http://localhost:8065", "localhost", externalUserId, "bot-secret"))
                .when(mattermost).exchange(code);
        String location = mvc.perform(get("/api/v1/platform-connections/mattermost/callback")
                        .param("code", code).param("state", state))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        assertThat(location).startsWith("pickip://platform/callback?provider=mattermost&connectionId=")
                .doesNotContain("bot-secret");
        mvc.perform(get("/api/v1/platform-connections/mattermost/callback")
                        .param("code", code).param("state", state))
                .andExpect(status().isUnauthorized());
        return Long.valueOf(query(location, "connectionId"));
    }

    private String authorize(Long owner) throws Exception {
        String location = mvc.perform(get("/api/v1/platform-connections/mattermost/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        assertThat(location).startsWith("http://localhost:8065/oauth/authorize?");
        return location;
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
