package com.pickip.webhook.discord;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.entities.emoji.EmojiUnion;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DiscordGatewayListenerTests {
    private final DiscordGatewayRetryQueue retries = mock(DiscordGatewayRetryQueue.class);
    private final DiscordGatewayListener listener = new DiscordGatewayListener(retries);

    @Test
    void snapshotsReactionBeforeSubmittingAndIgnoresDirectMessages() {
        listener.onReady(mock(ReadyEvent.class));
        MessageReactionAddEvent event = mock(MessageReactionAddEvent.class);
        Guild guild = mock(Guild.class);
        MessageChannelUnion channel = mock(MessageChannelUnion.class);
        EmojiUnion emoji = mock(EmojiUnion.class);
        when(event.isFromGuild()).thenReturn(true);
        when(event.getResponseNumber()).thenReturn(42L);
        when(event.getGuild()).thenReturn(guild);
        when(event.getChannel()).thenReturn(channel);
        when(event.getUserId()).thenReturn("200");
        when(event.getMessageId()).thenReturn("400");
        when(event.getEmoji()).thenReturn(emoji);
        when(emoji.getType()).thenReturn(Emoji.Type.UNICODE);
        when(emoji.getName()).thenReturn("✅");
        when(guild.getId()).thenReturn("100");
        when(channel.getId()).thenReturn("300");

        listener.onMessageReactionAdd(event);

        var captor = org.mockito.ArgumentCaptor.forClass(DiscordGatewayReaction.class);
        verify(retries).submit(captor.capture());
        DiscordGatewayReaction received = captor.getValue();
        assertThat(received.sequence()).isEqualTo(42);
        assertThat(received.guildId()).isEqualTo("100");
        assertThat(received.actorUserId()).isEqualTo("200");
        assertThat(received.channelId()).isEqualTo("300");
        assertThat(received.messageId()).isEqualTo("400");
        assertThat(received.emojiName()).isEqualTo("✅");
        assertThat(received.sessionKey()).isNotBlank();

        when(event.isFromGuild()).thenReturn(false);
        listener.onMessageReactionAdd(event);
        verify(retries).submit(any(DiscordGatewayReaction.class));

        when(event.isFromGuild()).thenReturn(true);
        listener.onReady(mock(ReadyEvent.class));
        listener.onMessageReactionAdd(event);
        var resumed = org.mockito.ArgumentCaptor.forClass(DiscordGatewayReaction.class);
        verify(retries, times(2)).submit(resumed.capture());
        assertThat(resumed.getAllValues().get(1).eventId()).isNotEqualTo(received.eventId());
    }

    @Test
    void ignoresReactionUntilGatewayIsReady() {
        MessageReactionAddEvent event = mock(MessageReactionAddEvent.class);
        when(event.isFromGuild()).thenReturn(true);

        listener.onMessageReactionAdd(event);

        verify(retries, never()).submit(any(DiscordGatewayReaction.class));
    }
}
