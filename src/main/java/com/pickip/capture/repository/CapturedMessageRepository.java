package com.pickip.capture.repository;

import com.pickip.capture.domain.MessageSnapshot;
import com.pickip.capture.domain.PendingCapture;
import com.pickip.platform.domain.PlatformProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Repository
public class CapturedMessageRepository {
    private final JdbcTemplate jdbc;

    public CapturedMessageRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Long saveSnapshot(Long userId, PlatformProvider provider, String workspaceName, PendingCapture event,
                             MessageSnapshot snapshot, Instant now) {
        Long id = jdbc.query("""
                INSERT INTO captured_messages
                    (user_id, connection_id, provider, workspace_id, workspace_name, channel_id, channel_name,
                     message_ts, message_text, author_id, author_name, permalink,
                     message_created_at, captured_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (user_id, provider, workspace_id, channel_id, message_ts) DO NOTHING
                RETURNING id
                """, rs -> rs.next() ? rs.getLong(1) : null,
                userId, event.connectionId(), provider.name(), event.workspaceId(), workspaceName, event.channelId(),
                snapshot.channelName(), event.messageId(), snapshot.text(), snapshot.authorId(),
                snapshot.authorName(), snapshot.permalink(), atUtc(snapshot.createdAt()), atUtc(now));
        if (id != null) return id;
        return jdbc.queryForObject("""
                SELECT id FROM captured_messages
                WHERE user_id = ? AND provider = ? AND workspace_id = ?
                  AND channel_id = ? AND message_ts = ?
                """, Long.class, userId, provider.name(), event.workspaceId(), event.channelId(), event.messageId());
    }

    public void addCategory(Long messageId, PendingCapture event, Instant now) {
        jdbc.update("""
                INSERT INTO captured_message_categories
                    (captured_message_id, category, trigger_emoji, created_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (captured_message_id, category, trigger_emoji) DO NOTHING
                """, messageId, event.category().name(), event.emoji(), atUtc(now));
    }

    private OffsetDateTime atUtc(Instant instant) { return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC); }
}
