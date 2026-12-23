package com.pickip.platform;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.config.DiscordProperties;
import com.pickip.platform.oauth.discord.DiscordOAuthClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DiscordOAuthClientTests {
    private static final String GRANT = """
            {"access_token":"user-token","token_type":"Bearer",
             "scope":"identify guilds.members.read","guild":{"id":"123","name":"Guild"}}
            """;
    private HttpServer server;
    private String base;
    private final AtomicReference<String> tokenAuthorization = new AtomicReference<>();
    private final AtomicReference<String> tokenForm = new AtomicReference<>();
    private final AtomicReference<String> userAuthorization = new AtomicReference<>();
    private final AtomicReference<String> botAuthorization = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void buildsGuildInstallAuthorizationAndVerifiesUserMemberAndBot() throws Exception {
        respond("/oauth2/token", 200, GRANT, exchange -> {
            tokenAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            tokenForm.set(readBody(exchange));
        });
        respond("/users/@me", 200, "{\"id\":\"456\"}", exchange ->
                userAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization")));
        respond("/users/@me/guilds/123/member", 200, "{\"user\":{\"id\":\"456\"}}", exchange -> {});
        respond("/guilds/123", 200, "{\"id\":\"123\",\"name\":\"Current name\"}", exchange ->
                botAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization")));
        server.start();

        String authorization = source().buildAuthorizationUri("state-1").toString();
        assertThat(authorization).contains("response_type=code", "scope=bot%20identify%20guilds.members.read",
                "permissions=66560", "state=state-1", "redirect_uri=");
        var workspace = source().exchange("valid-code");
        assertThat(workspace.workspaceId()).isEqualTo("123");
        assertThat(workspace.workspaceName()).isEqualTo("Current name");
        assertThat(workspace.userId()).isEqualTo("456");
        assertThat(workspace.credential()).isEqualTo("bot-secret");
        assertThat(tokenAuthorization.get()).startsWith("Basic ");
        assertThat(tokenForm.get()).contains("grant_type=authorization_code", "code=valid-code");
        assertThat(userAuthorization.get()).isEqualTo("Bearer user-token");
        assertThat(botAuthorization.get()).isEqualTo("Bot bot-secret");
    }

    @Test
    void rejectsGrantWithoutVerifiedGuild() {
        respond("/oauth2/token", 200, """
                {"access_token":"user-token","token_type":"Bearer","scope":"identify guilds.members.read"}
                """, exchange -> {});
        server.start();
        assertThatThrownBy(() -> source().exchange("code"))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo("DISCORD_OAUTH_ERROR"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"identify", "guilds.members.read"})
    void rejectsGrantMissingRequiredUserScope(String scope) {
        respond("/oauth2/token", 200, """
                {"access_token":"user-token","token_type":"Bearer",
                 "scope":"%s","guild":{"id":"123","name":"Guild"}}
                """.formatted(scope), exchange -> {});
        server.start();
        assertThatThrownBy(() -> source().exchange("code"))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo("DISCORD_OAUTH_ERROR"));
    }

    @Test
    void rejectsNonMemberEvenWhenBotIsInstalled() {
        respond("/oauth2/token", 200, GRANT, exchange -> {});
        respond("/users/@me", 200, "{\"id\":\"456\"}", exchange -> {});
        respond("/users/@me/guilds/123/member", 404, "{\"message\":\"Unknown Member\"}", exchange -> {});
        server.start();
        assertThatThrownBy(() -> source().exchange("code"))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo("DISCORD_GUILD_MEMBERSHIP_REQUIRED"));
    }

    @Test
    void rejectsGuildWithoutBotAccess() {
        respond("/oauth2/token", 200, GRANT, exchange -> {});
        respond("/users/@me", 200, "{\"id\":\"456\"}", exchange -> {});
        respond("/users/@me/guilds/123/member", 200, "{\"user\":{\"id\":\"456\"}}", exchange -> {});
        respond("/guilds/123", 404, "{\"message\":\"Unknown Guild\"}", exchange -> {});
        server.start();
        assertThatThrownBy(() -> source().exchange("code"))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo("DISCORD_BOT_NOT_INSTALLED"));
    }

    @Test
    void memberAuthorizationUsesOnlyUserScopesAndVerifiesSelectedMemberWithBot() {
        respond("/oauth2/token", 200, """
                {"access_token":"user-token","token_type":"Bearer","scope":"guilds identify"}
                """, exchange -> {});
        respond("/users/@me", 200, "{\"id\":\"456\"}", exchange -> {});
        respond("/users/@me/guilds", 200, "[{\"id\":\"123\"},{\"id\":\"789\"}]", exchange ->
                userAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization")));
        respond("/guilds/123", 200, "{\"id\":\"123\",\"name\":\"Guild\"}", exchange -> {});
        respond("/guilds/123/members/456", 200, "{\"user\":{\"id\":\"456\"}}", exchange ->
                botAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization")));
        server.start();

        DiscordOAuthClient client = source();
        assertThat(client.buildMemberAuthorizationUri("state").toString())
                .contains("scope=identify%20guilds").doesNotContain("scope=bot", "permissions=", "integration_type=");
        var grant = client.exchangeMember("code");
        assertThat(grant.userId()).isEqualTo("456");
        assertThat(grant.guildIds()).containsExactly("123", "789");
        assertThat(userAuthorization.get()).isEqualTo("Bearer user-token");
        assertThat(client.verifyMemberWorkspace("123", grant.userId()).credential()).isEqualTo("bot-secret");
        assertThat(botAuthorization.get()).isEqualTo("Bot bot-secret");
    }

    @Test
    void memberSelectionRejectsUserWhoLeftGuildAfterAuthorization() {
        respond("/guilds/123", 200, "{\"id\":\"123\",\"name\":\"Guild\"}", exchange -> {});
        respond("/guilds/123/members/456", 404, "{\"message\":\"Unknown Member\"}", exchange -> {});
        server.start();
        assertThatThrownBy(() -> source().verifyMemberWorkspace("123", "456"))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo("DISCORD_GUILD_MEMBERSHIP_REQUIRED"));
    }

    private DiscordOAuthClient source() {
        return new DiscordOAuthClient(new DiscordProperties("client", "secret", "bot-secret",
                base + "/callback", base + "/authorize", base + "/oauth2/token",
                base + "/users/@me", base + "/users/@me/guilds/{guildId}/member",
                base + "/guilds/{guildId}", base + "/users/@me/guilds?limit=200",
                base + "/guilds/{guildId}/members/{userId}"));
    }

    private String readBody(com.sun.net.httpserver.HttpExchange exchange) {
        try {
            return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void respond(String path, int status, String body,
                         java.util.function.Consumer<com.sun.net.httpserver.HttpExchange> inspect) {
        server.createContext(path, exchange -> {
            inspect.accept(exchange);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
    }
}
