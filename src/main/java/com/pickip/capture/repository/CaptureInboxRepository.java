package com.pickip.capture.repository;

import com.pickip.capture.domain.PendingCapture;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionCategory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.List;

@Repository
public class CaptureInboxRepository {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public CaptureInboxRepository(JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
    }

    public Optional<PendingCapture> claim(Instant now) {
        OffsetDateTime current = atUtc(now);
        return jdbc.query("""
                WITH candidate AS (
                    SELECT id FROM reaction_events
                    WHERE (status = 'PENDING' AND next_attempt_at <= ?)
                       OR (status = 'PROCESSING' AND lease_until <= ? AND attempts < 10)
                    ORDER BY id
                    FOR UPDATE SKIP LOCKED
                    LIMIT 1
                )
                UPDATE reaction_events event
                SET status = 'PROCESSING', attempts = attempts + 1,
                    lease_until = ?, last_error = NULL
                FROM candidate WHERE event.id = candidate.id
                RETURNING event.id, event.provider, event.connection_id, event.workspace_id,
                          event.channel_id, event.message_ts, event.reaction,
                          event.category, event.attempts
                """, rs -> rs.next() ? Optional.of(new PendingCapture(
                rs.getLong("id"), PlatformProvider.valueOf(rs.getString("provider")),
                rs.getLong("connection_id"), rs.getString("workspace_id"),
                rs.getString("channel_id"), rs.getString("message_ts"), rs.getString("reaction"),
                ReactionCategory.valueOf(rs.getString("category")), rs.getInt("attempts"))) : Optional.empty(),
                current, current, atUtc(now.plusSeconds(60)));
    }

    public void failExhaustedLeases(Instant now) {
        jdbc.update("""
                UPDATE reaction_events
                SET status = 'FAILED', lease_until = NULL, last_error = 'LEASE_EXHAUSTED'
                WHERE status = 'PROCESSING' AND lease_until <= ? AND attempts >= 10
                """, atUtc(now));
    }

    public boolean owns(PendingCapture event) {
        return Boolean.TRUE.equals(jdbc.query("""
                SELECT 1 FROM reaction_events
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                FOR UPDATE
                """, (ResultSetExtractor<Boolean>) rs -> rs.next(), event.eventId(), event.attempts()));
    }

    public void captured(PendingCapture event, Long messageId) {
        jdbc.update("""
                UPDATE reaction_events
                SET status = 'CAPTURED', captured_message_id = ?, lease_until = NULL,
                    last_error = NULL
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                """, messageId, event.eventId(), event.attempts());
    }

    public void ignored(PendingCapture event) {
        jdbc.update("""
                UPDATE reaction_events
                SET status = 'IGNORED', lease_until = NULL
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                """, event.eventId(), event.attempts());
    }

    public void park(PendingCapture event, String errorCode) {
        jdbc.update("""
                UPDATE reaction_events
                SET status = 'WAITING_CONNECTION', lease_until = NULL, last_error = ?
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                """, errorCode, event.eventId(), event.attempts());
    }

    public void retryNow(PendingCapture event, Instant now) {
        jdbc.update("""
                UPDATE reaction_events
                SET status = 'PENDING', attempts = 0, next_attempt_at = ?,
                    lease_until = NULL, last_error = NULL
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                """, atUtc(now), event.eventId(), event.attempts());
    }

    public void parkConnections(List<Long> connectionIds, String errorCode) {
        if (connectionIds.isEmpty()) return;
        namedJdbc.update("""
                UPDATE reaction_events
                SET status = 'WAITING_CONNECTION', lease_until = NULL, last_error = :errorCode
                WHERE connection_id IN (:ids) AND status IN ('PENDING', 'PROCESSING')
                """, new MapSqlParameterSource("ids", connectionIds).addValue("errorCode", errorCode));
    }

    public void resume(List<Long> connectionIds, Instant now) {
        if (connectionIds.isEmpty()) return;
        namedJdbc.update("""
                UPDATE reaction_events
                SET status = 'PENDING', attempts = 0, next_attempt_at = :now,
                    lease_until = NULL, last_error = NULL
                WHERE connection_id IN (:ids) AND status = 'WAITING_CONNECTION'
                """, new MapSqlParameterSource("ids", connectionIds).addValue("now", atUtc(now)));
    }

    public void discard(Long connectionId) {
        jdbc.update("""
                UPDATE reaction_events
                SET status = 'IGNORED', lease_until = NULL
                WHERE connection_id = ? AND status IN ('PENDING', 'PROCESSING', 'WAITING_CONNECTION')
                """, connectionId);
    }

    public void failed(PendingCapture event, String errorCode, boolean retryable, Instant now) {
        failed(event, errorCode, retryable, now, Duration.ZERO);
    }

    public void failed(PendingCapture event, String errorCode, boolean retryable, Instant now, Duration retryAfter) {
        boolean retry = retryable && event.attempts() < 10;
        long delaySeconds = Math.min(3600, 5L << Math.min(event.attempts() - 1, 10));
        Duration delay = Duration.ofSeconds(delaySeconds);
        if (retryAfter != null && retryAfter.compareTo(delay) > 0) delay = retryAfter;
        jdbc.update("""
                UPDATE reaction_events
                SET status = ?, next_attempt_at = ?, lease_until = NULL, last_error = ?
                WHERE id = ? AND status = 'PROCESSING' AND attempts = ?
                """, retry ? "PENDING" : "FAILED", atUtc(now.plus(delay)),
                errorCode.substring(0, Math.min(100, errorCode.length())), event.eventId(), event.attempts());
    }

    private OffsetDateTime atUtc(Instant instant) { return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC); }
}
