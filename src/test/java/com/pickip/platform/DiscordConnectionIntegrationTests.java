package com.pickip.platform;

import com.pickip.TestcontainersConfiguration;
import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.oauth.discord.DiscordOAuthClient;
import com.pickip.platform.oauth.discord.DiscordMemberGrant;
import com.pickip.reaction.domain.ReactionEvent;
import com.pickip.reaction.service.ReactionEventService;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.web.util.UriComponentsBuilder;
import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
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
class DiscordConnectionIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ReactionEventService reactions;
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

    @Test
    void ordinaryMemberSelectsOnlyInstalledGuildAndSharesInstallationWithOwner() throws Exception {
        Long owner = user();
        Long member = user();
        String install = mvc.perform(get("/api/v1/platform-connections/discord/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        doReturn(new ConnectedWorkspace("123", "Team", "456", "bot-secret"))
                .when(discord).exchange("install-code");
        String ownerCallback = mvc.perform(get("/api/v1/platform-connections/discord/callback")
                        .param("code", "install-code").param("state", query(install, "state"))
                        .param("iss", "https://discord.com"))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        String originalCredential = jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class);

        String start = responseUrl(mvc.perform(post("/api/v1/platform-connections/discord/app/authorize")
                        .with(jwt().jwt(token -> token.subject(member.toString()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "authorizationUrl");
        String ticket = fragment(start, "start");
        String authorization = responseUrl(mvc.perform(post("/api/v1/platform-connections/discord/flow/authorize")
                        .contentType(MediaType.APPLICATION_JSON).content(choice(ticket, "MEMBER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "authorizationUrl");
        assertThat(authorization).contains("scope=identify%20guilds").doesNotContain("permissions=");
        mvc.perform(post("/api/v1/platform-connections/discord/flow/authorize")
                        .contentType(MediaType.APPLICATION_JSON).content(choice(ticket, "INSTALL")))
                .andExpect(status().isUnauthorized());

        doReturn(new DiscordMemberGrant("789", List.of("123", "999"))).when(discord).exchangeMember("member-code");
        String selection = mvc.perform(get("/api/v1/platform-connections/discord/callback")
                        .param("code", "member-code").param("state", query(authorization, "state"))
                        .param("iss", "https://discord.com"))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        String selectionTicket = fragment(selection, "select");
        mvc.perform(post("/api/v1/platform-connections/discord/flow/guilds")
                        .contentType(MediaType.APPLICATION_JSON).content(ticket(selectionTicket)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("123")).andExpect(jsonPath("$[0].name").value("Team"));
        mvc.perform(post("/api/v1/platform-connections/discord/flow/connect")
                        .contentType(MediaType.APPLICATION_JSON).content(guild(selectionTicket, "999")))
                .andExpect(status().isForbidden());

        doReturn(new ConnectedWorkspace("123", "Team", "789", "bot-secret"))
                .when(discord).verifyMemberWorkspace("123", "789");
        String memberCallback = responseUrl(mvc.perform(post("/api/v1/platform-connections/discord/flow/connect")
                        .contentType(MediaType.APPLICATION_JSON).content(guild(selectionTicket, "123")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "returnUrl");
        assertThat(memberCallback).startsWith("pickip://platform/callback?provider=discord&connectionId=");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_installations", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_connections", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class)).isEqualTo(originalCredential);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_connection_attempts WHERE discord_user_id IS NOT NULL", Long.class)).isZero();
        mvc.perform(post("/api/v1/platform-connections/discord/flow/connect")
                        .contentType(MediaType.APPLICATION_JSON).content(guild(selectionTicket, "123")))
                .andExpect(status().isUnauthorized());

        Long ownerConnectionId = Long.valueOf(query(ownerCallback, "connectionId"));
        Long memberConnectionId = Long.valueOf(query(memberCallback, "connectionId"));
        jdbc.update("INSERT INTO reaction_rules (connection_id, emoji, category, created_at, updated_at) VALUES (?, '📌', 'IDEA', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)", ownerConnectionId);
        jdbc.update("INSERT INTO reaction_rules (connection_id, emoji, category, created_at, updated_at) VALUES (?, '📌', 'BOOKMARK', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)", memberConnectionId);
        reactions.accept(new ReactionEvent(PlatformProvider.DISCORD, "member-event", "123", "789", "📌", "100", "200", true));
        assertThat(jdbc.queryForObject("SELECT connection_id FROM reaction_events WHERE external_event_id = 'member-event'", Long.class))
                .isEqualTo(memberConnectionId);
        assertThat(jdbc.queryForObject("SELECT category FROM reaction_events WHERE external_event_id = 'member-event'", String.class))
                .isEqualTo("BOOKMARK");

        mvc.perform(delete("/api/v1/platform-connections/{id}", query(ownerCallback, "connectionId"))
                        .with(jwt().jwt(token -> token.subject(owner.toString())))).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM platform_installations", String.class)).isNotBlank();
        mvc.perform(get("/api/v1/platform-connections").with(jwt().jwt(token -> token.subject(member.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("CONNECTED"));
    }

    @Test
    void webChoiceSupportsExistingAdminInstallationFlow() throws Exception {
        Long owner = user();
        String start = responseUrl(mvc.perform(post("/api/v1/platform-connections/discord/web/authorize")
                        .with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "authorizationUrl");
        String authorization = responseUrl(mvc.perform(post("/api/v1/platform-connections/discord/flow/authorize")
                        .contentType(MediaType.APPLICATION_JSON).content(choice(fragment(start, "start"), "INSTALL")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "authorizationUrl");
        assertThat(authorization).contains("scope=bot%20identify%20guilds.members.read");
        doReturn(new ConnectedWorkspace("123", "Team", "456", "bot-secret")).when(discord).exchange("install-code");
        String location = mvc.perform(get("/api/v1/platform-connections/discord/callback")
                        .param("code", "install-code").param("state", query(authorization, "state"))
                        .param("iss", "https://discord.com"))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        assertThat(location).startsWith("http://localhost:5173/connections/callback?provider=discord&connectionId=");
    }

    private String responseUrl(String json, String property) { return JsonPath.read(json, "$." + property); }

    private String fragment(String url, String phase) {
        assertThat(URI.create(url).getPath()).isEqualTo("/discord/connect");
        String fragment = URI.create(url).getFragment();
        assertThat(fragment).startsWith(phase + "=");
        return fragment.substring(phase.length() + 1);
    }

    private String ticket(String value) { return "{\"ticket\":\"%s\"}".formatted(value); }
    private String choice(String value, String mode) { return "{\"ticket\":\"%s\",\"mode\":\"%s\"}".formatted(value, mode); }
    private String guild(String value, String id) { return "{\"ticket\":\"%s\",\"guildId\":\"%s\"}".formatted(value, id); }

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
