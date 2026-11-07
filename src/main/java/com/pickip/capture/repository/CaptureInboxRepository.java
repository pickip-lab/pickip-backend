package com.pickip.capture.repository;

import com.pickip.capture.domain.PendingCapture;
import com.pickip.reaction.domain.ReactionCategory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

@Repository
public class CaptureInboxRepository {
    private final JdbcTemplate jdbc;

    public CaptureInboxRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<PendingCapture> claim(Instant now) {
        OffsetDateTime current = atUtc(now);
        return jdbc.query("""
                WITH candidate AS (
                    SELECT id FROM slack_reaction_events
                    WHERE (status = 'PENDING' AND next_attempt_at <= ?)
                       OR (status = 'PROCESSING' AND lease_until <= ? AND attempts < 10)
                    ORDER BY id
                    FOR UPDATE SKIP LOCKED
                    LIMIT 1
                )
                UPDATE slack_reaction_events event
                SET status = 'PROCESSING', attempts = attempts + 1,
                    lease_until = ?, last_error = NULL
                FROM candidate WHERE event.id = candidate.id
                RETURNING event.id, event.connection_id, event.workspace_id,
                          event.channel_id, event.message_ts, event.reaction,
                          event.category, event.attempts
                """, rs -> rs.next() ? Optional.of(new PendingCapture(
                rs.getLong("id"), rs.getLong("connection_id"), rs.getString("workspace_id"),
                rs.getString("channel_id"), rs.getString("message_ts"), rs.getString("reaction"),
                ReactionCategory.valueOf(rs.getString("category")), rs.getInt("attempts"))) : Optional.empty(),
                current, current, atUtc(now.plusSeconds(60)));
    }

    public void failExhaustedLeases(Instant now) {
        jdbc.update("""
                UPDATE slack_reaction_events
                SET status = 'FAILED', lease_until = NULL, last_error = 'LEASE_EXHAUSTED'
                WHERE status = 'PROCESSING' AND lease_until <= ? AND attempts >= 10
                """, atUtc(now));
    }

    public boolean owns(PendingCapture event) {
        return Boolean.TRUE.equals(jdbc.query("""
                SELECT 1 FROM slack_reaction_events
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                FOR UPDATE
                """, (ResultSetExtractor<Boolean>) rs -> rs.next(), event.eventId(), event.attempts()));
    }

    public void captured(PendingCapture event, Long messageId) {
        jdbc.update("""
                UPDATE slack_reaction_events
                SET status = 'CAPTURED', captured_message_id = ?, lease_until = NULL,
                    last_error = NULL
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                """, messageId, event.eventId(), event.attempts());
    }

    public void ignored(PendingCapture event) {
        jdbc.update("""
                UPDATE slack_reaction_events
                SET status = 'IGNORED', lease_until = NULL
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                """, event.eventId(), event.attempts());
    }

    public void failed(PendingCapture event, String errorCode, boolean retryable, Instant now) {
        boolean retry = retryable && event.attempts() < 10;
        long delaySeconds = Math.min(3600, 5L << Math.min(event.attempts() - 1, 10));
        jdbc.update("""
                UPDATE slack_reaction_events
                SET status = ?, next_attempt_at = ?, lease_until = NULL, last_error = ?
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                """, retry ? "PENDING" : "FAILED", atUtc(now.plusSeconds(delaySeconds)),
                errorCode.substring(0, Math.min(100, errorCode.length())), event.eventId(), event.attempts());
    }

    private OffsetDateTime atUtc(Instant instant) { return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC); }
}
