package com.pickip.capture;

import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.discord.DiscordMessageSource;
import com.pickip.platform.config.DiscordCaptureProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DiscordMessageSourceTests {
    private HttpServer server;
    private String base;
    private final AtomicReference<String> authorization = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void readsMessageAndGuildPermalinkWithBotToken() {
        respond("/channels/100/messages/200", 200, """
                {"id":"200","channel_id":"100","content":"Decision text",
                 "timestamp":"2026-11-15T01:02:03Z",
                 "author":{"id":"300","global_name":"Jane","username":"jane"}}
                """, null);
        respond("/channels/100", 200, """
                {"id":"100","guild_id":"400","name":"general"}
                """, null);
        server.start();

        var snapshot = source().fetch("bot-secret", "100", "200");

        assertThat(snapshot.text()).isEqualTo("Decision text");
        assertThat(snapshot.authorId()).isEqualTo("300");
        assertThat(snapshot.authorName()).isEqualTo("Jane");
        assertThat(snapshot.channelName()).isEqualTo("general");
        assertThat(snapshot.permalink()).isEqualTo("https://discord.com/channels/400/100/200");
        assertThat(snapshot.createdAt()).isEqualTo(Instant.parse("2026-11-15T01:02:03Z"));
        assertThat(authorization.get()).isEqualTo("Bot bot-secret");
    }

    @Test
    void leavesMetadataEmptyWhenChannelIsUnavailable() {
        respond("/channels/100/messages/200", 200, """
                {"id":"200","channel_id":"100","content":"hello", "timestamp":"2026-11-15T01:02:03Z"}
                """, null);
        respond("/channels/100", 404, "{}", null);
        server.start();

        var snapshot = source().fetch("bot-secret", "100", "200");

        assertThat(snapshot.text()).isEqualTo("hello");
        assertThat(snapshot.permalink()).isNull();
        assertThat(snapshot.channelName()).isNull();
    }

    @Test
    void rejectsEmptyContentInsteadOfSavingAnIncompleteSnapshot() {
        respond("/channels/100/messages/200", 200, """
                {"id":"200","channel_id":"100","content":"", "timestamp":"2026-11-15T01:02:03Z"}
                """, null);
        server.start();

        assertThatThrownBy(() -> source().fetch("bot-secret", "100", "200"))
                .isInstanceOfSatisfying(CaptureSourceException.class, failure -> {
                    assertThat(failure.getErrorCode()).isEqualTo("DISCORD_EMPTY_MESSAGE_CONTENT");
                    assertThat(failure.isRetryable()).isFalse();
                });
    }

    @Test
    void marksInvalidBotTokenAsConnectionFailure() {
        respond("/channels/100/messages/200", 401, "{}", null);
        server.start();

        assertThatThrownBy(() -> source().fetch("bot-secret", "100", "200"))
                .isInstanceOfSatisfying(CaptureSourceException.class, failure -> {
                    assertThat(failure.getErrorCode()).isEqualTo("DISCORD_INVALID_BOT_TOKEN");
                    assertThat(failure.isConnectionFailure()).isTrue();
                    assertThat(failure.isRetryable()).isFalse();
                });
    }

    @Test
    void respectsRateLimitRetryAfter() {
        respond("/channels/100/messages/200", 429, "{}", "12.5");
        server.start();

        assertThatThrownBy(() -> source().fetch("bot-secret", "100", "200"))
                .isInstanceOfSatisfying(CaptureSourceException.class, failure -> {
                    assertThat(failure.getErrorCode()).isEqualTo("DISCORD_RATE_LIMITED");
                    assertThat(failure.isRetryable()).isTrue();
                    assertThat(failure.getRetryAfter()).isEqualTo(Duration.ofMillis(12_500));
                });
    }

    private DiscordMessageSource source() {
        return new DiscordMessageSource(new DiscordCaptureProperties(false,
                base + "/channels/{channelId}/messages/{messageId}", base + "/channels/{channelId}"));
    }

    private void respond(String path, int status, String body, String retryAfter) {
        server.createContext(path, exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            if (retryAfter != null) exchange.getResponseHeaders().set("Retry-After", retryAfter);
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
    }
}
