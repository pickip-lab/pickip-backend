package com.pickip.webhook.slack;

import com.pickip.common.exception.ApiException;
import com.pickip.reaction.service.ReactionEventService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class SlackEventService {
    private final ObjectMapper mapper;
    private final ReactionEventService reactions;

    public SlackEventService(ObjectMapper mapper, ReactionEventService reactions) {
        this.mapper = mapper;
        this.reactions = reactions;
    }

    public String accept(byte[] body) {
        JsonNode payload;
        try {
            payload = mapper.readTree(body);
        } catch (RuntimeException exception) {
            throw invalidEvent();
        }
        if (payload == null || !payload.isObject()) {
            throw invalidEvent();
        }
        String type = text(payload, "type");
        if ("url_verification".equals(type)) {
            String challenge = text(payload, "challenge");
            if (challenge == null || challenge.length() > 256) {
                throw invalidEvent();
            }
            return challenge;
        }
        if (!"event_callback".equals(type)) {
            return "";
        }
        JsonNode eventNode = payload.get("event");
        if (eventNode == null || !"reaction_added".equals(text(eventNode, "type"))) {
            return "";
        }
        SlackReactionEvent event = parseReaction(payload, eventNode);
        if (event.isDirectMessage()) return "";
        reactions.accept(event.toDomain());
        return "";
    }

    private SlackReactionEvent parseReaction(JsonNode payload, JsonNode event) {
        JsonNode item = event.get("item");
        String eventId = text(payload, "event_id");
        String workspace = text(payload, "team_id");
        String actor = text(event, "user");
        String reaction = text(event, "reaction");
        if (eventId == null || workspace == null || actor == null || reaction == null
                || eventId.length() > 255 || workspace.length() > 255 || actor.length() > 255
                || reaction.length() > 100) {
            throw invalidEvent();
        }
        String itemType = text(item, "type");
        String channelType = text(item, "channel_type");
        String channel = text(item, "channel");
        String messageTs = text(item, "ts");
        if (channel != null && channel.length() > 255 || messageTs != null && messageTs.length() > 32) {
            throw invalidEvent();
        }
        return new SlackReactionEvent(eventId, workspace, actor, reaction, itemType, channelType, channel, messageTs);
    }

    private String text(JsonNode node, String field) {
        if (node == null || !node.isObject()) return null;
        JsonNode value = node.get(field);
        return value != null && value.isTextual() && !value.textValue().isBlank() ? value.textValue() : null;
    }

    private ApiException invalidEvent() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SLACK_EVENT", "Slack 이벤트 형식이 올바르지 않습니다.");
    }
}
