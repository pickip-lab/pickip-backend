package com.pickip.capture.source.mattermost;

import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.MessageSource;
import com.pickip.platform.config.MattermostProperties;
import com.pickip.platform.domain.PlatformProvider;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.mattermost", name = "enabled", havingValue = "true")
public class MattermostMessageSource implements MessageSource {
    private final String apiUrl;
    private final String serverUrl;
    private final RestClient client;

    public MattermostMessageSource(MattermostProperties properties) {
        this.serverUrl = properties.serverUrl().strip().replaceAll("/+$", "");
        this.apiUrl = serverUrl + "/api/v4";
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @Override public PlatformProvider provider() { return PlatformProvider.MATTERMOST; }

    @Override
    public MessageSnapshot fetch(String token, String channelId, String messageId) {
        if (!id(channelId) || !id(messageId)) {
            throw new CaptureSourceException("INVALID_MATTERMOST_MESSAGE_ID", false);
        }
        JsonNode post = request("/posts/" + messageId, token);
        if (!messageId.equals(text(post, "id")) || !channelId.equals(text(post, "channel_id"))) {
            throw new CaptureSourceException("INVALID_MATTERMOST_POST", false);
        }
        String message = text(post, "message");
        String authorId = text(post, "user_id");
        long created = post.path("create_at").asLong(0);
        if (message == null || !id(authorId) || created <= 0) {
            throw new CaptureSourceException("INVALID_MATTERMOST_POST", false);
        }

        JsonNode channel = request("/channels/" + channelId, token);
        if (!channelId.equals(text(channel, "id"))) {
            throw new CaptureSourceException("INVALID_MATTERMOST_CHANNEL", false);
        }
        String channelType = text(channel, "type");
        if (!"O".equals(channelType) && !"P".equals(channelType)) {
            throw new CaptureSourceException("MATTERMOST_UNSUPPORTED_CHANNEL", false);
        }
        String channelName = text(channel, "display_name");
        if (channelName == null) channelName = text(channel, "name");

        String authorName = null;
        try {
            JsonNode author = request("/users/" + authorId, token);
            if (authorId.equals(text(author, "id"))) {
                authorName = text(author, "username");
            }
        } catch (CaptureSourceException exception) {
            if (exception.isConnectionFailure() || exception.isRetryable()) throw exception;
        }

        String permalink = null;
        String teamId = text(channel, "team_id");
        if (id(teamId)) {
            try {
                JsonNode team = request("/teams/" + teamId, token);
                if (teamId.equals(text(team, "id"))) {
                    String teamName = text(team, "name");
                    if (teamName != null && teamName.matches("[a-z0-9-]+")) {
                        permalink = serverUrl + "/" + teamName + "/pl/" + messageId;
                    }
                }
            } catch (CaptureSourceException exception) {
                if (exception.isConnectionFailure() || exception.isRetryable()) throw exception;
            }
        }
        return new MessageSnapshot(message, authorId, authorName, channelName, permalink,
                Instant.ofEpochMilli(created));
    }

    private JsonNode request(String path, String token) {
        try {
            JsonNode response = client.get().uri(apiUrl + path)
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve().body(JsonNode.class);
            if (response == null) throw new CaptureSourceException("EMPTY_MATTERMOST_RESPONSE", true);
            return response;
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            if (status == 401) throw new CaptureSourceException("MATTERMOST_INVALID_BOT_TOKEN", false, true);
            if (status == 403) throw new CaptureSourceException("MATTERMOST_PERMISSION_DENIED", false);
            if (status == 404) throw new CaptureSourceException("MATTERMOST_RESOURCE_NOT_FOUND", false);
            if (status == 429) throw new CaptureSourceException("MATTERMOST_RATE_LIMITED", true, false,
                    retryAfter(exception.getResponseHeaders() == null
                            ? null : exception.getResponseHeaders().getFirst("Retry-After")));
            throw new CaptureSourceException("MATTERMOST_API_ERROR", status >= 500);
        } catch (RestClientException exception) {
            throw new CaptureSourceException("MATTERMOST_TRANSPORT_ERROR", true);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.textValue().isBlank() ? value.textValue() : null;
    }

    private static boolean id(String value) { return value != null && value.matches("[a-z0-9]{26}"); }

    private static Duration retryAfter(String value) {
        if (value == null) return Duration.ZERO;
        try {
            double seconds = Double.parseDouble(value);
            if (!Double.isFinite(seconds) || seconds <= 0) return Duration.ZERO;
            return Duration.ofMillis((long) Math.min(86_400_000, Math.ceil(seconds * 1000)));
        } catch (NumberFormatException exception) {
            return Duration.ZERO;
        }
    }
}
