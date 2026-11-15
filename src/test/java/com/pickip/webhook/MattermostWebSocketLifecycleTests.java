package com.pickip.webhook;

import com.pickip.platform.config.MattermostCaptureProperties;
import com.pickip.platform.config.MattermostProperties;
import com.pickip.reaction.emoji.mattermost.MattermostReactionEmojiNormalizer;
import com.pickip.webhook.mattermost.MattermostReactionMapper;
import com.pickip.webhook.mattermost.MattermostReactionRetryQueue;
import com.pickip.webhook.mattermost.MattermostWebSocketLifecycle;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

class MattermostWebSocketLifecycleTests {
    @Test
    void authenticatesAndReceivesReactionFrame() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            server.setSoTimeout(5000);
            MattermostProperties properties = new MattermostProperties("http://127.0.0.1:" + server.getLocalPort(),
                    "client", "secret", "test-token", "callback");
            MattermostReactionRetryQueue queue = mock(MattermostReactionRetryQueue.class);
            MattermostWebSocketLifecycle lifecycle = new MattermostWebSocketLifecycle(
                    new MattermostCaptureProperties(true, 10, Duration.ofMillis(10), Duration.ofSeconds(1)),
                    properties, new MattermostReactionMapper(new ObjectMapper(),
                    new MattermostReactionEmojiNormalizer(), properties), queue);
            CompletableFuture<String> handshake = CompletableFuture.supplyAsync(() -> {
                try (var peer = server.accept()) {
                    peer.setSoTimeout(5000);
                    var input = peer.getInputStream();
                    var output = peer.getOutputStream();
                    ByteArrayOutputStream request = new ByteArrayOutputStream();
                    int lastFour = 0;
                    while (true) {
                        int next = input.read();
                        if (next < 0) throw new IllegalStateException("WebSocket handshake ended early");
                        request.write(next);
                        lastFour = (lastFour << 8) | next;
                        if (lastFour == 0x0d0a0d0a) break;
                    }
                    String headers = request.toString(StandardCharsets.US_ASCII);
                    String key = headers.lines().filter(line -> line.toLowerCase().startsWith("sec-websocket-key:"))
                            .findFirst().orElseThrow().split(":", 2)[1].strip();
                    byte[] digest = MessageDigest.getInstance("SHA-1")
                            .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
                    String accept = Base64.getEncoder().encodeToString(digest);
                    output.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\n"
                            + "Connection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    byte[] payload = frame().getBytes(StandardCharsets.UTF_8);
                    output.write(new byte[]{(byte) 0x81, (byte) 126,
                            (byte) (payload.length >>> 8), (byte) payload.length});
                    output.write(payload);
                    output.flush();
                    Thread.sleep(500);
                    return headers;
                } catch (Exception exception) {
                    throw new RuntimeException(exception);
                }
            });
            try {
                lifecycle.start();
                verify(queue, timeout(4000)).submit(argThat(event ->
                        event.emoji().equals("white_check_mark")
                                && event.workspaceId().equals(properties.serverUrl())));
                assertThat(handshake.get(5, TimeUnit.SECONDS)).contains("Authorization: Bearer test-token");
            } finally {
                lifecycle.stop();
            }
        }
    }

    private static String frame() {
        String reaction = "{\"user_id\":\"aaaaaaaaaaaaaaaaaaaaaaaaaa\","
                + "\"post_id\":\"bbbbbbbbbbbbbbbbbbbbbbbbbb\","
                + "\"emoji_name\":\"white_check_mark\",\"create_at\":123}";
        return "{\"event\":\"reaction_added\",\"data\":{\"reaction\":\""
                + reaction.replace("\"", "\\\"")
                + "\"},\"broadcast\":{\"channel_id\":\"cccccccccccccccccccccccccc\"}}";
    }
}
