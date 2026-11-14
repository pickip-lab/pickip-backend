package com.pickip.capture.repository;

import com.pickip.capture.domain.CapturedMessage;
import com.pickip.capture.domain.CapturedMessageCategory;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionCategory;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class CapturedMessageQueryRepository {
    private static final String COLUMNS = """
            m.id, m.connection_id, m.provider, m.workspace_id, m.workspace_name,
            m.channel_id, m.channel_name, m.message_ts, m.message_text,
            m.author_id, m.author_name, m.permalink, m.message_created_at, m.captured_at,
            m.categories_customized_at
            """;
    private final NamedParameterJdbcTemplate jdbc;

    public CapturedMessageQueryRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<CapturedMessage> list(Long userId, ReactionCategory category, PlatformProvider provider,
                                      Instant beforeAt, Long beforeId, int limit) {
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM captured_messages m WHERE m.user_id = :userId");
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId)
                .addValue("limit", limit);
        if (category != null) {
            sql.append(" AND ((m.categories_customized_at IS NULL AND EXISTS (")
                    .append("SELECT 1 FROM captured_message_categories c ")
                    .append("WHERE c.captured_message_id = m.id AND c.category = :category)) ")
                    .append("OR (m.categories_customized_at IS NOT NULL AND EXISTS (")
                    .append("SELECT 1 FROM captured_message_manual_categories mc ")
                    .append("WHERE mc.captured_message_id = m.id AND mc.category = :category)))");
            params.addValue("category", category.name());
        }
        if (provider != null) {
            sql.append(" AND m.provider = :provider");
            params.addValue("provider", provider.name());
        }
        if (beforeAt != null) {
            sql.append(" AND (m.captured_at, m.id) < (:beforeAt, :beforeId)");
            params.addValue("beforeAt", atUtc(beforeAt));
            params.addValue("beforeId", beforeId);
        }
        sql.append(" ORDER BY m.captured_at DESC, m.id DESC LIMIT :limit");
        return withCategories(jdbc.query(sql.toString(), params, rowMapper()));
    }

    public Optional<CapturedMessage> findByIdAndUserId(Long id, Long userId) {
        List<CapturedMessage> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM captured_messages m WHERE m.id = :id AND m.user_id = :userId",
                new MapSqlParameterSource("id", id).addValue("userId", userId), rowMapper());
        return withCategories(rows).stream().findFirst();
    }

    private List<CapturedMessage> withCategories(List<CapturedMessage> messages) {
        if (messages.isEmpty()) return messages;
        List<Long> ids = messages.stream().map(CapturedMessage::id).toList();
        List<CategoryRow> rows = jdbc.query("""
                SELECT captured_message_id, category, trigger_emoji
                FROM captured_message_categories
                WHERE captured_message_id IN (:ids)
                ORDER BY captured_message_id, category, trigger_emoji
                """, new MapSqlParameterSource("ids", ids),
                (rs, rowNum) -> new CategoryRow(rs.getLong("captured_message_id"),
                        new CapturedMessageCategory(ReactionCategory.valueOf(rs.getString("category")),
                                rs.getString("trigger_emoji"))));
        Map<Long, List<CapturedMessageCategory>> byMessage = new HashMap<>();
        for (CategoryRow row : rows) {
            byMessage.computeIfAbsent(row.messageId(), ignored -> new ArrayList<>()).add(row.category());
        }
        Map<Long, List<CapturedMessageCategory>> manual = new HashMap<>();
        if (messages.stream().anyMatch(CapturedMessage::categoriesCustomized)) {
            List<CategoryRow> overrides = jdbc.query("""
                    SELECT captured_message_id, category
                    FROM captured_message_manual_categories
                    WHERE captured_message_id IN (:ids)
                    ORDER BY captured_message_id, category
                    """, new MapSqlParameterSource("ids", ids),
                    (rs, rowNum) -> new CategoryRow(rs.getLong("captured_message_id"),
                            new CapturedMessageCategory(ReactionCategory.valueOf(rs.getString("category")), null)));
            for (CategoryRow row : overrides) {
                manual.computeIfAbsent(row.messageId(), ignored -> new ArrayList<>()).add(row.category());
            }
        }
        return messages.stream()
                .map(message -> {
                    List<CapturedMessageCategory> original = byMessage.getOrDefault(message.id(), List.of());
                    List<CapturedMessageCategory> effective = message.categoriesCustomized()
                            ? manual.getOrDefault(message.id(), List.of()) : original;
                    return message.withCategories(effective, original);
                })
                .toList();
    }

    private RowMapper<CapturedMessage> rowMapper() {
        return (rs, rowNum) -> new CapturedMessage(
                rs.getLong("id"), rs.getLong("connection_id"),
                PlatformProvider.valueOf(rs.getString("provider")),
                rs.getString("workspace_id"), rs.getString("workspace_name"),
                rs.getString("channel_id"), rs.getString("channel_name"),
                rs.getString("message_ts"), rs.getString("message_text"),
                rs.getString("author_id"), rs.getString("author_name"),
                rs.getString("permalink"), instant(rs, "message_created_at"),
                instant(rs, "captured_at"), rs.getObject("categories_customized_at") != null,
                List.of(), List.of());
    }

    private Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    private OffsetDateTime atUtc(Instant instant) { return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC); }

    private record CategoryRow(Long messageId, CapturedMessageCategory category) {}
}
