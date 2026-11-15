package com.pickip.common;

import com.pickip.TestcontainersConfiguration;
import com.pickip.common.maintenance.ExpiredRecordCleanup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ExpiredRecordCleanupIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired ExpiredRecordCleanup cleanup;

    @Test
    void removesOldTerminalEventsAndAttemptsButKeepsRecentEvents() {
        jdbc.update("DELETE FROM reaction_events");
        jdbc.update("DELETE FROM social_login_attempts");
        jdbc.update("DELETE FROM platform_connection_attempts");
        jdbc.update("""
                INSERT INTO reaction_events
                    (provider, external_event_id, workspace_id, actor_user_id, reaction, status, received_at)
                VALUES ('SLACK', 'old-ignored', 'T1', 'U1', 'bulb', 'IGNORED', now() - INTERVAL '100 days'),
                       ('SLACK', 'new-ignored', 'T1', 'U1', 'bulb', 'IGNORED', now())
                """);
        jdbc.update("""
                INSERT INTO reaction_events
                    (provider, external_event_id, workspace_id, actor_user_id, reaction,
                     channel_id, message_ts, connection_id, category, status, received_at)
                VALUES ('SLACK', 'old-wait', 'T1', 'U1', 'bulb', 'C1', '1.000001', 1,
                        'IDEA', 'WAITING_CONNECTION', now() - INTERVAL '70 days')
                """);
        jdbc.update("""
                INSERT INTO social_login_attempts
                    (provider, state_hash, code_challenge, app_redirect_uri, expires_at, created_at)
                VALUES ('KAKAO', repeat('a', 64), repeat('b', 43), 'pickip://auth/callback',
                        now() - INTERVAL '40 days', now() - INTERVAL '41 days')
                """);

        cleanup.run();

        assertThat(jdbc.queryForList("SELECT external_event_id FROM reaction_events", String.class))
                .containsExactlyInAnyOrder("new-ignored", "old-wait");
        assertThat(jdbc.queryForObject("SELECT status FROM reaction_events WHERE external_event_id = 'old-wait'",
                String.class)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM social_login_attempts", Integer.class)).isZero();
    }
}
