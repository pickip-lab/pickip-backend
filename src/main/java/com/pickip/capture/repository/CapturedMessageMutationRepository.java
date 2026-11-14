package com.pickip.capture.repository;

import com.pickip.capture.domain.PendingCapture;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionCategory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Repository
public class CapturedMessageMutationRepository {
    private final JdbcTemplate jdbc;

    public CapturedMessageMutationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean lockActiveUser(Long userId) {
        List<String> statuses = jdbc.queryForList(
                "SELECT status FROM users WHERE id = ? FOR UPDATE", String.class, userId);
        return !statuses.isEmpty() && "ACTIVE".equals(statuses.getFirst());
    }

    public Optional<MessageSourceKey> lockOwnedMessage(Long userId, Long messageId) {
        List<MessageSourceKey> rows = jdbc.query("""
                SELECT id, connection_id, provider, workspace_id, channel_id, message_ts
                FROM captured_messages
                WHERE id = ? AND user_id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new MessageSourceKey(rs.getLong("id"),
                rs.getLong("connection_id"), PlatformProvider.valueOf(rs.getString("provider")),
                rs.getString("workspace_id"), rs.getString("channel_id"), rs.getString("message_ts")),
                messageId, userId);
        return rows.stream().findFirst();
    }

    public boolean isDeletedSource(Long userId, PlatformProvider provider, PendingCapture event) {
        return !jdbc.queryForList("""
                SELECT id FROM deleted_captured_messages
                WHERE user_id = ? AND provider = ? AND workspace_id = ?
                  AND channel_id = ? AND message_ts = ?
                """, Long.class, userId, provider.name(), event.workspaceId(),
                event.channelId(), event.messageTs()).isEmpty();
    }

    public void replaceCategories(Long messageId, List<ReactionCategory> categories, Instant now) {
        jdbc.update("UPDATE captured_messages SET categories_customized_at = ? WHERE id = ?",
                atUtc(now), messageId);
        jdbc.update("DELETE FROM captured_message_manual_categories WHERE captured_message_id = ?", messageId);
        for (ReactionCategory category : categories) {
            jdbc.update("""
                    INSERT INTO captured_message_manual_categories
                        (captured_message_id, category, created_at)
                    VALUES (?, ?, ?)
                    """, messageId, category.name(), atUtc(now));
        }
    }

    public void resetCategories(Long messageId) {
        jdbc.update("DELETE FROM captured_message_manual_categories WHERE captured_message_id = ?", messageId);
        jdbc.update("UPDATE captured_messages SET categories_customized_at = NULL WHERE id = ?", messageId);
    }

    public void delete(Long userId, MessageSourceKey key, Instant now) {
        jdbc.update("""
                INSERT INTO deleted_captured_messages
                    (user_id, provider, workspace_id, channel_id, message_ts, deleted_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (user_id, provider, workspace_id, channel_id, message_ts) DO NOTHING
                """, userId, key.provider().name(), key.workspaceId(), key.channelId(),
                key.messageTs(), atUtc(now));
        jdbc.update("DELETE FROM captured_message_manual_categories WHERE captured_message_id = ?", key.id());
        jdbc.update("DELETE FROM captured_message_categories WHERE captured_message_id = ?", key.id());
        jdbc.update("DELETE FROM captured_messages WHERE id = ? AND user_id = ?", key.id(), userId);
        jdbc.update("UPDATE slack_reaction_events SET captured_message_id = NULL WHERE captured_message_id = ?", key.id());
        if (key.provider() == PlatformProvider.SLACK) {
            jdbc.update("""
                    UPDATE slack_reaction_events
                    SET status = 'IGNORED', lease_until = NULL
                    WHERE connection_id = ? AND workspace_id = ? AND channel_id = ?
                      AND message_ts = ? AND status IN ('PENDING', 'PROCESSING')
                    """, key.connectionId(), key.workspaceId(), key.channelId(), key.messageTs());
        }
    }

    private OffsetDateTime atUtc(Instant instant) { return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC); }

    public record MessageSourceKey(Long id, Long connectionId, PlatformProvider provider,
                                   String workspaceId, String channelId, String messageTs) {}
}
