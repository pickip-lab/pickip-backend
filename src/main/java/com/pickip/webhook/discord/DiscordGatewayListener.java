package com.pickip.webhook.discord;

import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.discord", name = "enabled", havingValue = "true")
public class DiscordGatewayListener extends ListenerAdapter {
    private static final Logger log = LoggerFactory.getLogger(DiscordGatewayListener.class);
    private final DiscordGatewayRetryQueue retries;
    private final AtomicReference<String> sessionKey = new AtomicReference<>();

    public DiscordGatewayListener(DiscordGatewayRetryQueue retries) { this.retries = retries; }

    @Override
    public void onReady(ReadyEvent event) {
        sessionKey.set(UUID.randomUUID().toString());
    }

    @Override
    public void onMessageReactionAdd(MessageReactionAddEvent event) {
        if (!event.isFromGuild()) return;
        String currentSession = sessionKey.get();
        if (currentSession == null) return;
        try {
            String customId = event.getEmoji().getType() == Emoji.Type.CUSTOM
                    ? event.getEmoji().asCustom().getId() : null;
            retries.submit(new DiscordGatewayReaction(currentSession, event.getResponseNumber(),
                    event.getGuild().getId(), event.getUserId(), event.getChannel().getId(),
                    event.getMessageId(), event.getEmoji().getName(), customId));
        } catch (RuntimeException exception) {
            log.error("Discord Reaction 이벤트를 처리하지 못했습니다.", exception);
        }
    }
}
