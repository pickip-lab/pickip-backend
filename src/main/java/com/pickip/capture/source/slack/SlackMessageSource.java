package com.pickip.capture.source.slack;

import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.MessageSource;
import com.pickip.platform.config.SlackProperties;
import com.pickip.platform.domain.PlatformProvider;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;

@Component
public class SlackMessageSource implements MessageSource {
    private static final Set<String> CONNECTION_ERRORS = Set.of(
            "invalid_auth", "not_authed", "account_inactive", "token_expired",
            "token_revoked", "missing_scope", "not_allowed_token_type", "team_access_not_granted");
    private static final Set<String> PERMANENT_ERRORS = Set.of(
            "message_not_found", "channel_not_found", "missing_scope", "no_permission",
            "not_in_channel", "invalid_auth", "not_authed", "account_inactive",
            "invalid_arguments", "token_expired", "token_revoked", "not_allowed_token_type",
            "team_access_not_granted");
    private final SlackProperties properties;
    private final RestClient client;

    public SlackMessageSource(SlackProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @Override public PlatformProvider provider() { return PlatformProvider.SLACK; }

    @Override
    public MessageSnapshot fetch(String token, String channelId, String messageTs) {
        if (channelId.startsWith("D")) throw new CaptureSourceException("UNSUPPORTED_CONVERSATION", false);
        JsonNode response = request(properties.reactionsGetUri(), token,
                "channel", channelId, "timestamp", messageTs);
        requireOk(response);
        JsonNode message = response.get("message");
        if (!"message".equals(value(response, "type")) || message == null
                || !messageTs.equals(value(message, "ts"))) {
            throw new CaptureSourceException("INVALID_MESSAGE_RESPONSE", false);
        }
        String authorId = value(message, "user");
        if (authorId == null) authorId = value(message, "bot_id");
        String channelName = channelName(token, channelId);
        String authorName = authorName(token, authorId);
        String permalink = value(message, "permalink");
        return new MessageSnapshot(value(message, "text") == null ? "" : value(message, "text"),
                authorId, authorName, channelName, permalink, parseTimestamp(messageTs));
    }

    private String channelName(String token, String channelId) {
        try {
            JsonNode result = request(properties.conversationInfoUri(), token, "channel", channelId);
            requireOk(result);
            JsonNode channel = result.get("channel");
            if (channel != null && (channel.path("is_im").asBoolean(false)
                    || channel.path("is_mpim").asBoolean(false))) {
                throw new CaptureSourceException("UNSUPPORTED_CONVERSATION", false);
            }
            // A G-prefixed ID may be a private channel or a group DM.
            if (channelId.startsWith("G") && (channel == null || !channel.path("is_group").asBoolean(false))) {
                throw new CaptureSourceException("UNVERIFIED_CONVERSATION_TYPE", true);
            }
            return value(channel, "name");
        } catch (CaptureSourceException exception) {
            if (exception.isConnectionFailure() || channelId.startsWith("G")
                    || "UNSUPPORTED_CONVERSATION".equals(exception.getErrorCode())) throw exception;
            return null;
        }
    }

    private String authorName(String token, String authorId) {
        if (authorId == null || authorId.startsWith("B")) return null;
        try {
            JsonNode result = request(properties.userInfoUri(), token, "user", authorId);
            requireOk(result);
            JsonNode user = result.get("user");
            String name = value(user, "real_name");
            return name == null ? value(user, "name") : name;
        } catch (CaptureSourceException exception) {
            if (exception.isConnectionFailure()) throw exception;
            return null;
        }
    }

    private JsonNode request(String endpoint, String token, String... params) {
        var builder = UriComponentsBuilder.fromUriString(endpoint);
        for (int i = 0; i < params.length; i += 2) builder.queryParam(params[i], params[i + 1]);
        URI uri = builder.build().encode().toUri();
        try {
            JsonNode response = client.get().uri(uri)
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve().body(JsonNode.class);
            if (response == null) throw new CaptureSourceException("EMPTY_SLACK_RESPONSE", true);
            return response;
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 429) {
                throw new CaptureSourceException("ratelimited", true, false, retryAfter(exception));
            }
            throw new CaptureSourceException("SLACK_TRANSPORT_ERROR", true);
        } catch (RestClientException exception) {
            throw new CaptureSourceException("SLACK_TRANSPORT_ERROR", true);
        }
    }

    private Duration retryAfter(RestClientResponseException exception) {
        String value = exception.getResponseHeaders() == null
                ? null : exception.getResponseHeaders().getFirst("Retry-After");
        if (value == null) return Duration.ZERO;
        try {
            return Duration.ofSeconds(Math.min(3600, Math.max(0, Long.parseLong(value.trim()))));
        } catch (NumberFormatException ignored) {
            return Duration.ZERO;
        }
    }

    private void requireOk(JsonNode response) {
        if (isOk(response)) return;
        String error = value(response, "error");
        if (error == null) error = "UNKNOWN_SLACK_ERROR";
        throw new CaptureSourceException(error, !PERMANENT_ERRORS.contains(error),
                CONNECTION_ERRORS.contains(error));
    }

    private boolean isOk(JsonNode response) {
        JsonNode ok = response.get("ok");
        return ok != null && ok.isBoolean() && ok.booleanValue();
    }

    private String value(JsonNode node, String field) {
        if (node == null || !node.isObject()) return null;
        JsonNode value = node.get(field);
        return value != null && value.isTextual() && !value.textValue().isBlank() ? value.textValue() : null;
    }

    private Instant parseTimestamp(String ts) {
        try {
            String[] parts = ts.split("\\.", -1);
            if (parts.length != 2 || parts[1].isEmpty() || parts[1].length() > 9) throw new NumberFormatException();
            return Instant.ofEpochSecond(Long.parseLong(parts[0]),
                    Integer.parseInt((parts[1] + "000000000").substring(0, 9)));
        } catch (NumberFormatException exception) {
            throw new CaptureSourceException("INVALID_MESSAGE_TIMESTAMP", false);
        }
    }
}
