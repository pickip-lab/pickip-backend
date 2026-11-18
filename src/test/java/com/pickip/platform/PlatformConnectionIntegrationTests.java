package com.pickip.platform;

import com.pickip.TestcontainersConfiguration;
import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.oauth.slack.SlackOAuthClient;
import com.pickip.platform.service.PlatformConnectionService;
import com.pickip.platform.domain.PlatformProvider;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.UriComponentsBuilder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class PlatformConnectionIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean SlackOAuthClient slack;
    @Autowired PlatformConnectionService platforms;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM platform_connection_attempts");
        jdbc.update("DELETE FROM platform_connections");
        jdbc.update("DELETE FROM platform_installations");
        jdbc.update("DELETE FROM social_login_attempts");
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM social_accounts");
        jdbc.update("DELETE FROM users");
    }

    @Test
    void connectsOnlyForRequestingUserAndNeverExposesCredential() throws Exception {
        Long owner = createUser();
        Long another = createUser();

        mvc.perform(get("/api/v1/platform-connections/slack/authorize"))
                .andExpect(status().isUnauthorized());
        MvcResult authorize = mvc.perform(get("/api/v1/platform-connections/slack/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isFound()).andReturn();
        String slackUrl = authorize.getResponse().getHeader("Location");
        assertThat(slackUrl).startsWith("https://slack.com/oauth/v2/authorize");
        assertThat(query(slackUrl, "redirect_uri"))
                .isEqualTo("http://localhost/api/v1/platform-connections/slack/callback");
        String state = query(slackUrl, "state");

        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "wrong-code").param("state", "wrong-state"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CONNECTION_STATE"));

        doReturn(new ConnectedWorkspace("T123", "Example Workspace", "U123", "xoxb-secret-token"))
                .when(slack).exchange("valid-code");
        MvcResult callback = mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "valid-code").param("state", state))
                .andExpect(status().isFound()).andReturn();
        String location = callback.getResponse().getHeader("Location");
        assertThat(location).startsWith("pickip://platform/callback?provider=slack&connectionId=");
        assertThat(location).doesNotContain("xoxb-secret-token");
        Long id = Long.valueOf(query(location, "connectionId"));

        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "valid-code").param("state", state))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/platform-connections")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].workspaceId").value("T123"))
                .andExpect(jsonPath("$[0].status").value("CONNECTED"))
                .andExpect(jsonPath("$[0].encryptedCredential").doesNotExist());
        mvc.perform(get("/api/v1/platform-connections")
                        .with(jwt().jwt(token -> token.subject(another.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete("/api/v1/platform-connections/{id}", id)
                        .with(jwt().jwt(token -> token.subject(another.toString()))))
                .andExpect(status().isNotFound());

        String stored = jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations",
                String.class);
        assertThat(stored).isNotEqualTo("xoxb-secret-token").isNotBlank();
        mvc.perform(delete("/api/v1/platform-connections/{id}", id)
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations",
                String.class)).isEmpty();
        mvc.perform(get("/api/v1/platform-connections")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(jsonPath("$[0].status").value("DISCONNECTED"));
    }

    @Test
    void webAuthorizationReturnsUrlAndCallbackReturnsToWeb() throws Exception {
        Long owner = createUser();
        mvc.perform(post("/api/v1/platform-connections/slack/web/authorize"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/platform-connections/unknown/web/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PLATFORM_PROVIDER"));
        MvcResult response = mvc.perform(post("/api/v1/platform-connections/slack/web/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorizationUrl").isNotEmpty())
                .andReturn();
        String authorizationUrl = com.jayway.jsonpath.JsonPath.read(
                response.getResponse().getContentAsString(), "$.authorizationUrl");
        assertThat(authorizationUrl).startsWith("https://slack.com/oauth/v2/authorize");
        String state = query(authorizationUrl, "state");

        doReturn(new ConnectedWorkspace("T-web", "Web Workspace", "U-web", "xoxb-web-token"))
                .when(slack).exchange("web-code");
        MvcResult callback = mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "web-code").param("state", state))
                .andExpect(status().isFound()).andReturn();
        assertThat(callback.getResponse().getHeader("Location"))
                .startsWith("http://localhost:5173/connections/callback?provider=slack&connectionId=");
    }

    @Test
    void appAuthorizationReturnsUrlAndCallbackReturnsToApp() throws Exception {
        Long owner = createUser();
        mvc.perform(post("/api/v1/platform-connections/slack/app/authorize"))
                .andExpect(status().isUnauthorized());
        MvcResult authorization = mvc.perform(post("/api/v1/platform-connections/slack/app/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorizationUrl").isNotEmpty())
                .andReturn();
        String url = com.jayway.jsonpath.JsonPath.read(
                authorization.getResponse().getContentAsString(), "$.authorizationUrl");
        String state = query(url, "state");

        doReturn(new ConnectedWorkspace("T-app", "App Workspace", "U-app", "xoxb-app-token"))
                .when(slack).exchange("app-code");
        MvcResult callback = mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "app-code").param("state", state))
                .andExpect(status().isFound()).andReturn();
        assertThat(callback.getResponse().getHeader("Location"))
                .startsWith("pickip://platform/callback?provider=slack&connectionId=");
    }

    @Test
    void deniedWebAuthorizationReturnsToWebAndCannotBeReplayed() throws Exception {
        Long owner = createUser();
        MvcResult authorization = mvc.perform(post("/api/v1/platform-connections/slack/web/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andReturn();
        String url = com.jayway.jsonpath.JsonPath.read(
                authorization.getResponse().getContentAsString(), "$.authorizationUrl");
        String state = query(url, "state");

        MvcResult denied = mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("state", state).param("error", "access_denied"))
                .andExpect(status().isFound()).andReturn();
        assertThat(denied.getResponse().getHeader("Location"))
                .isEqualTo("http://localhost:5173/connections/callback?provider=slack&error=authorization_denied");
        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("state", state).param("error", "access_denied"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("state", state).param("code", "later-code"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void providerExchangeRunsOutsideDatabaseTransaction() throws Exception {
        Long owner = createUser();
        String state = begin(owner);
        AtomicBoolean duringTransaction = new AtomicBoolean(true);
        doAnswer(invocation -> {
            duringTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new ConnectedWorkspace("T-no-lock", "Team", "U1", "xoxb-token");
        }).when(slack).exchange("no-lock-code");

        platforms.complete(PlatformProvider.SLACK, "no-lock-code", state);

        assertThat(duringTransaction).isFalse();
    }

    @Test
    void simultaneousFirstConnectionsShareOneInstallation() throws Exception {
        Long firstUser = createUser();
        Long secondUser = createUser();
        String firstState = begin(firstUser);
        String secondState = begin(secondUser);
        doReturn(new ConnectedWorkspace("T-shared", "Team", "U1", "xoxb-one"))
                .when(slack).exchange("first-concurrent-code");
        doReturn(new ConnectedWorkspace("T-shared", "Team", "U2", "xoxb-two"))
                .when(slack).exchange("second-concurrent-code");
        CountDownLatch start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                start.await();
                return platforms.complete(PlatformProvider.SLACK, "first-concurrent-code", firstState);
            });
            var second = workers.submit(() -> {
                start.await();
                return platforms.complete(PlatformProvider.SLACK, "second-concurrent-code", secondState);
            });
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_installations", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_connections", Integer.class)).isEqualTo(2);
    }

    @Test
    void reconnectsSameWorkspaceWithoutDuplicatingConnection() throws Exception {
        Long owner = createUser();
        doReturn(new ConnectedWorkspace("T123", "First", "U123", "xoxb-first"))
                .when(slack).exchange("first-code");
        String firstState = begin(owner);
        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "first-code").param("state", firstState))
                .andExpect(status().isFound());
        doReturn(new ConnectedWorkspace("T123", "Renamed", "U456", "xoxb-second"))
                .when(slack).exchange("second-code");
        String secondState = begin(owner);
        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "second-code").param("state", secondState))
                .andExpect(status().isFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_connections", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_installations", Integer.class)).isEqualTo(1);
        mvc.perform(get("/api/v1/platform-connections")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(jsonPath("$[0].workspaceName").value("Renamed"));
    }

    @Test
    void disconnectOneUserKeepsSharedInstallationUntilLastUserLeaves() throws Exception {
        Long firstUser = createUser();
        Long secondUser = createUser();
        doReturn(new ConnectedWorkspace("T123", "Team", "U1", "xoxb-one"))
                .when(slack).exchange("first-code");
        String firstState = begin(firstUser);
        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "first-code").param("state", firstState))
                .andExpect(status().isFound());
        doReturn(new ConnectedWorkspace("T123", "Team", "U2", "xoxb-two"))
                .when(slack).exchange("second-code");
        String secondState = begin(secondUser);
        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "second-code").param("state", secondState))
                .andExpect(status().isFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_installations", Integer.class)).isEqualTo(1);
        Long firstConnectionId = jdbc.queryForObject(
                "SELECT id FROM platform_connections WHERE user_id = ?", Long.class, firstUser);
        Long secondConnectionId = jdbc.queryForObject(
                "SELECT id FROM platform_connections WHERE user_id = ?", Long.class, secondUser);
        mvc.perform(delete("/api/v1/platform-connections/{id}", firstConnectionId)
                        .with(jwt().jwt(token -> token.subject(firstUser.toString()))))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM platform_installations", String.class))
                .isEqualTo("CONNECTED");
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class))
                .isNotEmpty();
        mvc.perform(delete("/api/v1/platform-connections/{id}", secondConnectionId)
                        .with(jwt().jwt(token -> token.subject(secondUser.toString()))))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM platform_installations", String.class))
                .isEqualTo("DISCONNECTED");
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class))
                .isEmpty();
    }

    @Test
    void sameSlackActorCannotBeLinkedToTwoPickipAccounts() throws Exception {
        Long firstUser = createUser();
        Long secondUser = createUser();
        doReturn(new ConnectedWorkspace("T123", "Team", "U1", "xoxb-one"))
                .when(slack).exchange("first-code");
        String firstState = begin(firstUser);
        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "first-code").param("state", firstState))
                .andExpect(status().isFound());
        doReturn(new ConnectedWorkspace("T123", "Team", "U1", "xoxb-two"))
                .when(slack).exchange("second-code");
        String secondState = begin(secondUser);
        mvc.perform(get("/api/v1/platform-connections/slack/callback")
                        .param("code", "second-code").param("state", secondState))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLATFORM_USER_ALREADY_CONNECTED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_connections", Integer.class)).isEqualTo(1);
    }

    @Test
    void connectionTablesUseIdentityAndNoPhysicalForeignKeys() {
        for (String table : new String[]{"platform_connections", "platform_connection_attempts", "platform_installations"}) {
            Integer count = jdbc.queryForObject("""
                    SELECT count(*) FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name = ?
                      AND column_name = 'id' AND data_type = 'bigint' AND is_identity = 'YES'
                    """, Integer.class, table);
            assertThat(count).isEqualTo(1);
        }
        Integer foreignKeys = jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.table_constraints
                WHERE table_schema = 'public' AND table_name IN ('platform_connections', 'platform_connection_attempts', 'platform_installations')
                  AND constraint_type = 'FOREIGN KEY'
                """, Integer.class);
        assertThat(foreignKeys).isZero();
    }

    private String begin(Long userId) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/platform-connections/slack/authorize")
                        .with(jwt().jwt(token -> token.subject(userId.toString()))))
                .andExpect(status().isFound()).andReturn();
        return query(result.getResponse().getHeader("Location"), "state");
    }

    private Long createUser() {
        return jdbc.queryForObject("""
                INSERT INTO users (status, created_at, updated_at)
                VALUES ('ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING id
                """, Long.class);
    }

    private String query(String uri, String name) {
        return UriComponentsBuilder.fromUriString(uri).build().getQueryParams().getFirst(name);
    }
}
