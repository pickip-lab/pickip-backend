package com.pickip.capture;

import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.slack.SlackMessageSource;
import com.pickip.platform.config.SlackProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlackMessageSourceTests {
    private HttpServer server;
    private String base;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> query = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void readsReactedMessageAndTreatsOptionalNameFailureAsMissingMetadata() {
        respond("/reactions.get", "{" + "\"ok\":true,\"type\":\"message\",\"message\":{"
                + "\"ts\":\"1234567890.123456\",\"text\":\"Decision text\",\"user\":\"U123\","
                + "\"permalink\":\"https://example.slack.com/archives/C1/p1234567890123456\"}}");
        respond("/conversations.info", "{\"ok\":false,\"error\":\"channel_not_found\"}");
        respond("/users.info", "{\"ok\":true,\"user\":{\"real_name\":\"Jane\"}}");
        server.start();

        var snapshot = source().fetch("xoxb-secret", "C1", "1234567890.123456");
        assertThat(snapshot.text()).isEqualTo("Decision text");
        assertThat(snapshot.authorId()).isEqualTo("U123");
        assertThat(snapshot.authorName()).isEqualTo("Jane");
        assertThat(snapshot.channelName()).isNull();
        assertThat(snapshot.createdAt()).isEqualTo(Instant.parse("2009-02-13T23:31:30.123456Z"));
        assertThat(snapshot.permalink()).endsWith("p1234567890123456");
        assertThat(authorization.get()).isEqualTo("Bearer xoxb-secret");
        assertThat(query.get()).contains("channel=C1", "timestamp=1234567890.123456");
    }

    @Test
    void classifiesMissingMessageAsPermanentFailure() {
        respond("/reactions.get", "{\"ok\":false,\"error\":\"message_not_found\"}");
        server.start();
        assertThatThrownBy(() -> source().fetch("xoxb-secret", "C1", "1234567890.123456"))
                .isInstanceOfSatisfying(CaptureSourceException.class, exception -> {
                    assertThat(exception.isRetryable()).isFalse();
                    assertThat(exception.getErrorCode()).isEqualTo("message_not_found");
                });
    }

    @Test
    void classifiesMissingScopeAsConnectionFailure() {
        respond("/reactions.get", "{\"ok\":false,\"error\":\"missing_scope\"}");
        server.start();
        assertThatThrownBy(() -> source().fetch("xoxb-secret", "C1", "1234567890.123456"))
                .isInstanceOfSatisfying(CaptureSourceException.class, exception -> {
                    assertThat(exception.isRetryable()).isFalse();
                    assertThat(exception.isConnectionFailure()).isTrue();
                });
    }

    @Test
    void propagatesConnectionFailureFromOptionalMetadataLookup() {
        respond("/reactions.get", "{\"ok\":true,\"type\":\"message\",\"message\":{"
                + "\"ts\":\"1234567890.123456\",\"text\":\"Decision text\",\"user\":\"U123\"}}");
        respond("/conversations.info", "{\"ok\":false,\"error\":\"missing_scope\"}");
        server.start();

        assertThatThrownBy(() -> source().fetch("xoxb-secret", "C1", "1234567890.123456"))
                .isInstanceOfSatisfying(CaptureSourceException.class, exception -> {
                    assertThat(exception.getErrorCode()).isEqualTo("missing_scope");
                    assertThat(exception.isConnectionFailure()).isTrue();
                });
    }

    @Test
    void refusesGroupDmEvenWhenReactionResponseContainsMessage() {
        respond("/reactions.get", "{\"ok\":true,\"type\":\"message\",\"message\":{"
                + "\"ts\":\"1234567890.123456\",\"text\":\"Private\"}}");
        respond("/conversations.info", "{\"ok\":true,\"channel\":{\"is_mpim\":true}}");
        server.start();

        assertThatThrownBy(() -> source().fetch("xoxb-secret", "G1", "1234567890.123456"))
                .isInstanceOfSatisfying(CaptureSourceException.class, exception -> {
                    assertThat(exception.getErrorCode()).isEqualTo("UNSUPPORTED_CONVERSATION");
                    assertThat(exception.isRetryable()).isFalse();
                });
    }

    @Test
    void respectsSlackRetryAfterOnRateLimit() {
        server.createContext("/reactions.get", exchange -> {
            exchange.getResponseHeaders().set("Retry-After", "120");
            exchange.sendResponseHeaders(429, -1);
            exchange.close();
        });
        server.start();

        assertThatThrownBy(() -> source().fetch("xoxb-secret", "C1", "1234567890.123456"))
                .isInstanceOfSatisfying(CaptureSourceException.class, exception -> {
                    assertThat(exception.getErrorCode()).isEqualTo("ratelimited");
                    assertThat(exception.getRetryAfter().getSeconds()).isEqualTo(120);
                });
    }

    private SlackMessageSource source() {
        return new SlackMessageSource(new SlackProperties("id", "secret", "sign", "redirect",
                "authorize", "token", "scope", base + "/reactions.get",
                base + "/conversations.info", base + "/users.info"));
    }

    private void respond(String path, String body) {
        server.createContext(path, exchange -> {
            if ("/reactions.get".equals(path)) {
                authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                query.set(exchange.getRequestURI().getRawQuery());
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
    }
}
