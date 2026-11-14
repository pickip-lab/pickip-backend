package com.pickip.reaction.repository;

import com.pickip.reaction.domain.ReactionCategory;
import com.pickip.reaction.domain.ReactionEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Repository
public class ReactionEventInboxRepository {
    private final JdbcTemplate jdbc;

    public ReactionEventInboxRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Long claim(ReactionEvent event, Instant receivedAt) {
        return jdbc.query("""
                INSERT INTO reaction_events
                    (provider, external_event_id, workspace_id, actor_user_id, reaction,
                     channel_id, message_ts, status, received_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'IGNORED', ?)
                ON CONFLICT (provider, external_event_id) DO NOTHING
                RETURNING id
                """, result -> result.next() ? result.getLong(1) : null,
                event.provider().name(), event.externalEventId(), event.workspaceId(), event.actorUserId(),
                event.emoji(), event.channelId(), event.messageId(),
                OffsetDateTime.ofInstant(receivedAt, ZoneOffset.UTC));
    }

    public void markPending(Long eventId, Long connectionId, ReactionCategory category) {
        jdbc.update("""
                UPDATE reaction_events
                SET connection_id = ?, category = ?, status = 'PENDING'
                WHERE id = ?
                """, connectionId, category.name(), eventId);
    }

    public void markWaiting(Long eventId, Long connectionId, ReactionCategory category) {
        jdbc.update("""
                UPDATE reaction_events
                SET connection_id = ?, category = ?, status = 'WAITING_CONNECTION'
                WHERE id = ?
                """, connectionId, category.name(), eventId);
    }
}
