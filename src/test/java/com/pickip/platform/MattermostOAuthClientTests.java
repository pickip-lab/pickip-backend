package com.pickip.platform;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.config.MattermostProperties;
import com.pickip.platform.oauth.mattermost.MattermostOAuthClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MattermostOAuthClientTests {
    private HttpServer server;
    private String base;
    private final AtomicReference<String> tokenForm = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void verifiesHumanAndBotOnConfiguredServer() {
        token("""
                {"access_token":"oauth-user-token","token_type":"Bearer"}
                """);
        users(200, """
                {"id":"human-id","username":"jane","is_bot":false,"delete_at":0}
                """, 200, """
                {"id":"bot-id","username":"pickip","is_bot":true,"delete_at":0}
                """);
        server.start();

        MattermostOAuthClient client = source();
        String authorize = client.buildAuthorizationUri("state-1").toString();
        assertThat(authorize).startsWith(base + "/oauth/authorize?")
                .contains("response_type=code", "client_id=client", "state=state-1", "redirect_uri=");
        var workspace = client.exchange("valid-code");

        assertThat(tokenForm.get()).contains("grant_type=authorization_code", "code=valid-code",
                "client_id=client", "client_secret=secret");
        assertThat(workspace.workspaceId()).isEqualTo(base);
        assertThat(workspace.workspaceName()).isEqualTo("127.0.0.1");
        assertThat(workspace.userId()).isEqualTo("human-id");
        assertThat(workspace.credential()).isEqualTo("bot-secret");
    }

    @Test
    void rejectsInvalidGrantBeforeLookingUpUsers() {
        token("""
                {"token_type":"Bearer"}
                """);
        server.start();

        assertThatThrownBy(() -> source().exchange("code"))
                .isInstanceOfSatisfying(ApiException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("MATTERMOST_OAUTH_ERROR"));
    }

    @Test
    void rejectsTokenThatDoesNotBelongToABot() {
        token("""
                {"access_token":"oauth-user-token","token_type":"Bearer"}
                """);
        users(200, """
                {"id":"human-id","is_bot":false,"delete_at":0}
                """, 200, """
                {"id":"other-human","is_bot":false,"delete_at":0}
                """);
        server.start();

        assertThatThrownBy(() -> source().exchange("code"))
                .isInstanceOfSatisfying(ApiException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("MATTERMOST_BOT_UNAVAILABLE"));
    }

    @Test
    void classifiesRevokedBotTokenSeparately() {
        token("""
                {"access_token":"oauth-user-token","token_type":"Bearer"}
                """);
        users(200, """
                {"id":"human-id","is_bot":false,"delete_at":0}
                """, 401, "{}");
        server.start();

        assertThatThrownBy(() -> source().exchange("code"))
                .isInstanceOfSatisfying(ApiException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("MATTERMOST_BOT_UNAVAILABLE"));
    }

    @Test
    void rejectsServerUrlWithEmbeddedCredentialsOrQuery() {
        assertThatThrownBy(() -> new MattermostOAuthClient(new MattermostProperties(
                "https://user:password@example.com", "client", "secret", "bot-secret", "https://callback")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MattermostOAuthClient(new MattermostProperties(
                "https://example.com?target=other", "client", "secret", "bot-secret", "https://callback")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MattermostOAuthClient(new MattermostProperties(
                "http://example.com", "client", "secret", "bot-secret", "https://callback")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private MattermostOAuthClient source() {
        return new MattermostOAuthClient(new MattermostProperties(base + "/", "client", "secret",
                "bot-secret", "https://pickip.example/callback"));
    }

    private void token(String body) {
        server.createContext("/oauth/access_token", exchange -> {
            tokenForm.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, body);
        });
    }

    private void users(int humanStatus, String human, int botStatus, String bot) {
        server.createContext("/api/v4/users/me", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            if ("Bearer oauth-user-token".equals(authorization)) respond(exchange, humanStatus, human);
            else if ("Bearer bot-secret".equals(authorization)) respond(exchange, botStatus, bot);
            else respond(exchange, 401, "{}");
        });
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) { output.write(bytes); }
    }
}
