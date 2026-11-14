package com.pickip.webhook.slack;

import com.pickip.reaction.domain.ReactionCategory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Repository
public class SlackEventInboxRepository {
    private final JdbcTemplate jdbc;

    public SlackEventInboxRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Long claim(SlackReactionEvent event, Instant receivedAt) {
        return jdbc.query("""
                INSERT INTO slack_reaction_events
                    (slack_event_id, workspace_id, actor_user_id, reaction, channel_id, message_ts, status, received_at)
                VALUES (?, ?, ?, ?, ?, ?, 'IGNORED', ?)
                ON CONFLICT (slack_event_id) DO NOTHING
                RETURNING id
                """, result -> result.next() ? result.getLong(1) : null,
                event.eventId(), event.workspaceId(), event.actorUserId(), event.reaction(),
                event.channelId(), event.messageTs(), OffsetDateTime.ofInstant(receivedAt, ZoneOffset.UTC));
    }

    public void markPending(Long eventId, Long connectionId, ReactionCategory category) {
        jdbc.update("""
                UPDATE slack_reaction_events
                SET connection_id = ?, category = ?, status = 'PENDING'
                WHERE id = ?
                """, connectionId, category.name(), eventId);
    }

    public void markWaiting(Long eventId, Long connectionId, ReactionCategory category) {
        jdbc.update("""
                UPDATE slack_reaction_events
                SET connection_id = ?, category = ?, status = 'WAITING_CONNECTION'
                WHERE id = ?
                """, connectionId, category.name(), eventId);
    }
}
