package com.pickip.common.maintenance;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.function.IntSupplier;

@Component
public class ExpiredRecordCleanup {
    private static final int MAX_BATCHES_PER_RUN = 20;
    private final JdbcTemplate jdbc;
    private final MaintenanceProperties properties;
    private final Clock clock;

    public ExpiredRecordCleanup(JdbcTemplate jdbc, MaintenanceProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${pickip.maintenance.interval:1h}",
            initialDelayString = "${pickip.maintenance.initial-delay:1m}")
    public void run() {
        Instant now = clock.instant();
        OffsetDateTime eventCutoff = utc(now.minus(properties.eventRetention()));
        OffsetDateTime waitCutoff = utc(now.minus(properties.connectionWaitLimit()));
        OffsetDateTime authCutoff = utc(now.minus(properties.authRetention()));
        repeat(() -> jdbc.update("""
                WITH expired AS (
                    SELECT id FROM reaction_events
                    WHERE status = 'WAITING_CONNECTION' AND received_at < ?
                    ORDER BY received_at, id LIMIT ? FOR UPDATE SKIP LOCKED
                )
                UPDATE reaction_events events
                SET status = 'FAILED', last_error = 'CONNECTION_WAIT_EXPIRED'
                FROM expired WHERE events.id = expired.id
                """, waitCutoff, properties.batchSize()));
        repeat(() -> jdbc.update("""
                DELETE FROM reaction_events WHERE id IN (
                    SELECT id FROM reaction_events
                    WHERE status IN ('IGNORED', 'CAPTURED', 'FAILED') AND received_at < ?
                    ORDER BY received_at, id LIMIT ? FOR UPDATE SKIP LOCKED
                )
                """, eventCutoff, properties.batchSize()));
        repeat(() -> jdbc.update("""
                DELETE FROM social_login_attempts WHERE id IN (
                    SELECT id FROM social_login_attempts WHERE expires_at < ?
                    ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED
                )
                """, authCutoff, properties.batchSize()));
        repeat(() -> jdbc.update("""
                DELETE FROM platform_connection_attempts WHERE id IN (
                    SELECT id FROM platform_connection_attempts WHERE expires_at < ?
                    ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED
                )
                """, authCutoff, properties.batchSize()));
        repeat(() -> jdbc.update("""
                DELETE FROM refresh_tokens WHERE id IN (
                    SELECT id FROM refresh_tokens
                    WHERE expires_at < ? OR revoked_at < ?
                    ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED
                )
                """, authCutoff, authCutoff, properties.batchSize()));
    }

    private void repeat(IntSupplier cleanup) {
        for (int batch = 0; batch < MAX_BATCHES_PER_RUN; batch++) {
            if (cleanup.getAsInt() < properties.batchSize()) return;
        }
    }

    private OffsetDateTime utc(Instant instant) { return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC); }
}
