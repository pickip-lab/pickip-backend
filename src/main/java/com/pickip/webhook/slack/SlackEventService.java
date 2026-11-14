package com.pickip.webhook.slack;

import com.pickip.auth.domain.UserStatus;
import com.pickip.auth.repository.UserRepository;
import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.ConnectionStatus;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.repository.PlatformConnectionRepository;
import com.pickip.platform.repository.PlatformInstallationRepository;
import com.pickip.reaction.repository.ReactionRuleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;

@Service
public class SlackEventService {
    private final ObjectMapper mapper;
    private final SlackEventInboxRepository inbox;
    private final PlatformInstallationRepository installations;
    private final PlatformConnectionRepository connections;
    private final ReactionRuleRepository rules;
    private final UserRepository users;
    private final Clock clock;

    public SlackEventService(ObjectMapper mapper, SlackEventInboxRepository inbox,
                             PlatformInstallationRepository installations, PlatformConnectionRepository connections,
                             ReactionRuleRepository rules, UserRepository users, Clock clock) {
        this.mapper = mapper;
        this.inbox = inbox;
        this.installations = installations;
        this.connections = connections;
        this.rules = rules;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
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
        Long eventId = inbox.claim(event, clock.instant());
        if (eventId == null || !event.isMessage()) {
            return "";
        }
        installations.findForUpdate(PlatformProvider.SLACK, event.workspaceId())
                .filter(installation -> installation.getStatus() == ConnectionStatus.CONNECTED
                        || installation.getStatus() == ConnectionStatus.ERROR)
                .ifPresent(installation -> connections.findByProviderAndExternalWorkspaceIdAndExternalUserIdAndStatusIn(
                                PlatformProvider.SLACK, event.workspaceId(), event.actorUserId(),
                                List.of(ConnectionStatus.CONNECTED, ConnectionStatus.ERROR))
                        .filter(connection -> connection.getInstallationId().equals(installation.getId()))
                        .filter(connection -> users.findById(connection.getUserId())
                                .filter(user -> user.getStatus() == UserStatus.ACTIVE).isPresent())
                        .ifPresent(connection -> rules.findByConnectionIdAndEmoji(connection.getId(), event.reaction())
                                .ifPresent(rule -> {
                                    if (installation.getStatus() == ConnectionStatus.ERROR
                                            || connection.getStatus() == ConnectionStatus.ERROR) {
                                        inbox.markWaiting(eventId, connection.getId(), rule.getCategory());
                                    } else {
                                        inbox.markPending(eventId, connection.getId(), rule.getCategory());
                                    }
                                })));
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
        String channel = text(item, "channel");
        String messageTs = text(item, "ts");
        if (channel != null && channel.length() > 255 || messageTs != null && messageTs.length() > 32) {
            throw invalidEvent();
        }
        return new SlackReactionEvent(eventId, workspace, actor, reaction, itemType, channel, messageTs);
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
