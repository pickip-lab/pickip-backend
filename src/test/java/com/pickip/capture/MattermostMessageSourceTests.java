package com.pickip.capture;

import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.mattermost.MattermostMessageSource;
import com.pickip.platform.config.MattermostProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MattermostMessageSourceTests {
    private static final String POST = "bbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String CHANNEL = "cccccccccccccccccccccccccc";
    private static final String AUTHOR = "aaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String TEAM = "dddddddddddddddddddddddddd";
    private HttpServer server;
    private MattermostMessageSource source;
    private String channelType = "O";
    private int postStatus = 200;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v4/", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer bot-token");
            String path = exchange.getRequestURI().getPath();
            int status = path.equals("/api/v4/posts/" + POST) ? postStatus : 200;
            String body = switch (path) {
                case "/api/v4/posts/" + POST -> "{\"id\":\"" + POST + "\",\"channel_id\":\"" + CHANNEL
                        + "\",\"user_id\":\"" + AUTHOR + "\",\"message\":\"Decision\",\"create_at\":1731632523000}";
                case "/api/v4/channels/" + CHANNEL -> "{\"id\":\"" + CHANNEL + "\",\"type\":\""
                        + channelType + "\",\"display_name\":\"General\",\"team_id\":\"" + TEAM + "\"}";
                case "/api/v4/users/" + AUTHOR -> "{\"id\":\"" + AUTHOR + "\",\"username\":\"author\"}";
                case "/api/v4/teams/" + TEAM -> "{\"id\":\"" + TEAM + "\",\"name\":\"my-team\"}";
                default -> "{}";
            };
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        source = new MattermostMessageSource(new MattermostProperties(
                "http://127.0.0.1:" + server.getAddress().getPort(), "id", "secret", "token", "callback"));
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void fetchesPostChannelAuthorAndTeamPermalink() {
        var snapshot = source.fetch("bot-token", CHANNEL, POST);
        assertThat(snapshot.text()).isEqualTo("Decision");
        assertThat(snapshot.authorName()).isEqualTo("author");
        assertThat(snapshot.channelName()).isEqualTo("General");
        assertThat(snapshot.createdAt()).isEqualTo(Instant.ofEpochMilli(1731632523000L));
        assertThat(snapshot.permalink()).isEqualTo("http://127.0.0.1:" + server.getAddress().getPort()
                + "/my-team/pl/" + POST);
    }

    @Test
    void rejectsDirectMessageChannel() {
        channelType = "D";
        assertThatThrownBy(() -> source.fetch("bot-token", CHANNEL, POST))
                .isInstanceOf(CaptureSourceException.class)
                .extracting("errorCode").isEqualTo("MATTERMOST_UNSUPPORTED_CHANNEL");
    }

    @Test
    void reportsInvalidBotTokenAsConnectionFailure() {
        postStatus = 401;
        assertThatThrownBy(() -> source.fetch("bot-token", CHANNEL, POST))
                .isInstanceOfSatisfying(CaptureSourceException.class, exception -> {
                    assertThat(exception.isConnectionFailure()).isTrue();
                    assertThat(exception.isRetryable()).isFalse();
                });
    }
}
