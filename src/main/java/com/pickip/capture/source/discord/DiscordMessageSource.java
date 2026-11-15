package com.pickip.capture.source.discord;

import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.source.CaptureSourceException;
import com.pickip.capture.source.MessageSource;
import com.pickip.platform.config.DiscordCaptureProperties;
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
import java.time.format.DateTimeParseException;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.discord", name = "enabled", havingValue = "true")
public class DiscordMessageSource implements MessageSource {
    private final DiscordCaptureProperties properties;
    private final RestClient client;

    public DiscordMessageSource(DiscordCaptureProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @Override public PlatformProvider provider() { return PlatformProvider.DISCORD; }

    @Override
    public MessageSnapshot fetch(String token, String channelId, String messageId) {
        if (!snowflake(channelId) || !snowflake(messageId)) {
            throw new CaptureSourceException("INVALID_DISCORD_MESSAGE_ID", false);
        }
        JsonNode message = request(properties.messageUri(), token, channelId, messageId);
        if (!messageId.equals(value(message, "id")) || !channelId.equals(value(message, "channel_id"))) {
            throw new CaptureSourceException("INVALID_DISCORD_MESSAGE_RESPONSE", false);
        }
        String content = value(message, "content");
        if (content == null) {
            throw new CaptureSourceException("DISCORD_EMPTY_MESSAGE_CONTENT", false);
        }
        JsonNode author = message.get("author");
        String authorId = value(author, "id");
        String authorName = value(author, "global_name");
        if (authorName == null) authorName = value(author, "username");
        Instant createdAt;
        try {
            createdAt = Instant.parse(value(message, "timestamp"));
        } catch (DateTimeParseException | NullPointerException exception) {
            throw new CaptureSourceException("INVALID_DISCORD_MESSAGE_TIMESTAMP", false);
        }

        String channelName = null;
        String permalink = null;
        try {
            JsonNode channel = request(properties.channelUri(), token, channelId);
            if (channelId.equals(value(channel, "id"))) {
                channelName = value(channel, "name");
                String guildId = value(channel, "guild_id");
                if (snowflake(guildId)) {
                    permalink = "https://discord.com/channels/" + guildId + "/" + channelId + "/" + messageId;
                }
            }
        } catch (CaptureSourceException exception) {
            if (exception.isConnectionFailure() || exception.isRetryable()) throw exception;
        }
        return new MessageSnapshot(content, authorId, authorName,
                channelName, permalink, createdAt);
    }

    private JsonNode request(String endpoint, String token, String... ids) {
        try {
            JsonNode response = client.get().uri(endpoint, (Object[]) ids)
                    .headers(headers -> headers.set("Authorization", "Bot " + token))
                    .retrieve().body(JsonNode.class);
            if (response == null) throw new CaptureSourceException("EMPTY_DISCORD_RESPONSE", true);
            return response;
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            if (status == 401) throw new CaptureSourceException("DISCORD_INVALID_BOT_TOKEN", false, true);
            if (status == 403) throw new CaptureSourceException("DISCORD_PERMISSION_DENIED", false);
            if (status == 404) throw new CaptureSourceException("DISCORD_MESSAGE_NOT_FOUND", false);
            if (status == 429) {
                throw new CaptureSourceException("DISCORD_RATE_LIMITED", true, false,
                        retryAfter(exception.getResponseHeaders() == null
                                ? null : exception.getResponseHeaders().getFirst("Retry-After")));
            }
            throw new CaptureSourceException("DISCORD_API_ERROR", status >= 500);
        } catch (RestClientException exception) {
            throw new CaptureSourceException("DISCORD_TRANSPORT_ERROR", true);
        }
    }

    private Duration retryAfter(String header) {
        if (header == null) return Duration.ZERO;
        try {
            double seconds = Double.parseDouble(header);
            if (!Double.isFinite(seconds) || seconds <= 0) return Duration.ZERO;
            return Duration.ofMillis((long) Math.min(86_400_000, Math.ceil(seconds * 1000)));
        } catch (NumberFormatException exception) {
            return Duration.ZERO;
        }
    }

    private String value(JsonNode node, String field) {
        if (node == null || !node.isObject()) return null;
        JsonNode value = node.get(field);
        return value != null && value.isTextual() && !value.textValue().isBlank() ? value.textValue() : null;
    }

    private boolean snowflake(String id) { return id != null && id.matches("[0-9]{1,20}"); }
}
