package com.pickip.webhook.mattermost;

import com.pickip.platform.config.MattermostCaptureProperties;
import com.pickip.platform.config.MattermostProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.mattermost", name = "enabled", havingValue = "true")
public class MattermostWebSocketLifecycle {
    private static final Logger log = LoggerFactory.getLogger(MattermostWebSocketLifecycle.class);
    private static final int MAX_FRAME_LENGTH = 64 * 1024;
    private final MattermostCaptureProperties capture;
    private final MattermostProperties mattermost;
    private final MattermostReactionMapper mapper;
    private final MattermostReactionRetryQueue queue;
    private final HttpClient client = HttpClient.newHttpClient();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread worker = new Thread(task, "mattermost-websocket");
        worker.setDaemon(true);
        return worker;
    });
    private final AtomicLong generation = new AtomicLong();
    private volatile WebSocket socket;
    private volatile String status = "DISABLED";
    private volatile long lastPongNanos;
    private volatile boolean stopped;
    private ScheduledFuture<?> reconnect;
    private int failures;

    public MattermostWebSocketLifecycle(MattermostCaptureProperties capture, MattermostProperties mattermost,
                                        MattermostReactionMapper mapper, MattermostReactionRetryQueue queue) {
        this.capture = capture;
        this.mattermost = mattermost;
        this.mapper = mapper;
        this.queue = queue;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!capture.websocketEnabled()) return;
        status = "CONNECTING";
        scheduler.scheduleAtFixedRate(this::heartbeat, 30, 30, TimeUnit.SECONDS);
        scheduler.execute(this::connect);
    }

    private void connect() {
        if (stopped) return;
        status = "CONNECTING";
        long attempt = generation.incrementAndGet();
        URI endpoint = URI.create(mattermost.serverUrl().strip().replaceAll("/+$", "")
                .replaceFirst("^http", "ws") + "/api/v4/websocket");
        client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + mattermost.botToken())
                .buildAsync(endpoint, new Listener(attempt))
                .whenComplete((connected, error) -> {
                    if (error != null) {
                        log.warn("Mattermost WebSocket 연결 실패: {}", error.toString());
                        disconnected(attempt);
                    }
                });
    }

    private void heartbeat() {
        WebSocket current = socket;
        long attempt = generation.get();
        if (stopped || current == null || !"CONNECTED".equals(status)) return;
        if (System.nanoTime() - lastPongNanos > TimeUnit.SECONDS.toNanos(90)) {
            log.warn("Mattermost WebSocket 응답이 없어 재연결합니다.");
            current.abort();
            disconnected(attempt);
            return;
        }
        current.sendPing(ByteBuffer.wrap(new byte[]{1}))
                .whenComplete((ignored, error) -> {
                    if (error != null) {
                        log.warn("Mattermost WebSocket ping 실패: {}", error.toString());
                        current.abort();
                        disconnected(attempt);
                    }
                });
    }

    private synchronized void disconnected(long attempt) {
        if (stopped || attempt != generation.get()) return;
        socket = null;
        status = "DISCONNECTED";
        if (reconnect != null && !reconnect.isDone()) return;
        long delay = Math.min(60, 1L << Math.min(failures++, 6));
        reconnect = scheduler.schedule(this::connect, delay, TimeUnit.SECONDS);
    }

    public String status() { return status; }

    @PreDestroy
    public synchronized void stop() {
        stopped = true;
        generation.incrementAndGet();
        status = "STOPPED";
        if (reconnect != null) reconnect.cancel(false);
        WebSocket current = socket;
        socket = null;
        if (current != null) current.abort();
        scheduler.shutdownNow();
        client.close();
    }

    private class Listener implements WebSocket.Listener {
        private final long attempt;
        private final StringBuilder frame = new StringBuilder();

        private Listener(long attempt) { this.attempt = attempt; }

        @Override
        public void onOpen(WebSocket webSocket) {
            if (stopped || attempt != generation.get()) {
                webSocket.abort();
                return;
            }
            socket = webSocket;
            lastPongNanos = System.nanoTime();
            failures = 0;
            status = "CONNECTED";
            log.info("Mattermost WebSocket 연결됨");
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            if (attempt != generation.get() || stopped) return CompletableFuture.completedFuture(null);
            if (frame.length() + data.length() > MAX_FRAME_LENGTH) {
                frame.setLength(0);
                log.warn("Mattermost WebSocket 이벤트 크기 제한 초과");
                webSocket.abort();
                disconnected(attempt);
                return CompletableFuture.completedFuture(null);
            }
            frame.append(data);
            if (last) {
                mapper.map(frame.toString()).ifPresent(queue::submit);
                frame.setLength(0);
            }
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
            if (attempt == generation.get()) lastPongNanos = System.nanoTime();
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            log.warn("Mattermost WebSocket 종료. status={}", statusCode);
            disconnected(attempt);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            log.warn("Mattermost WebSocket 오류: {}", error.toString());
            webSocket.abort();
            disconnected(attempt);
        }
    }
}
