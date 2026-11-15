package com.pickip.platform;

import com.pickip.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class PlatformMigrationIntegrationTests {
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @Test
    void v3MovesExistingCredentialsToOneInstallationPerWorkspace() {
        String schema = "migration_test";
        Flyway.configure().dataSource(dataSource).schemas(schema)
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("2"))
                .load().migrate();

        jdbc.update("""
                INSERT INTO migration_test.platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, encrypted_credential, status, connected_at)
                VALUES (1, 'SLACK', 'T1', 'Team', 'U1', 'old-token', 'CONNECTED', CURRENT_TIMESTAMP - INTERVAL '1 day'),
                       (2, 'SLACK', 'T1', 'Team', 'U2', 'new-token', 'CONNECTED', CURRENT_TIMESTAMP)
                """);

        Flyway.configure().dataSource(dataSource).schemas(schema)
                .locations("classpath:db/migration")
                .load().migrate();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM migration_test.platform_installations", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT encrypted_credential FROM migration_test.platform_installations", String.class))
                .isEqualTo("new-token");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM migration_test.platform_connections c
                JOIN migration_test.platform_installations i ON c.installation_id = i.id
                WHERE c.external_workspace_id = i.external_workspace_id
                """, Integer.class)).isEqualTo(2);
    }

    @Test
    void v10PreservesSlackEventsAndScopesDeduplicationByProvider() {
        String schema = "reaction_migration_test";
        Flyway.configure().dataSource(dataSource).schemas(schema)
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("9"))
                .load().migrate();

        Long oldId = jdbc.queryForObject("""
                INSERT INTO reaction_migration_test.slack_reaction_events
                    (slack_event_id, workspace_id, actor_user_id, reaction, channel_id,
                     message_ts, connection_id, category, status, received_at)
                VALUES ('same-id', 'W1', 'U1', 'bulb', 'C1', '1234567890.123456',
                        42, 'IDEA', 'WAITING_CONNECTION', CURRENT_TIMESTAMP)
                RETURNING id
                """, Long.class);

        Flyway.configure().dataSource(dataSource).schemas(schema)
                .locations("classpath:db/migration")
                .load().migrate();

        assertThat(jdbc.queryForObject("""
                SELECT provider || ':' || external_event_id || ':' || status
                FROM reaction_migration_test.reaction_events WHERE id = ?
                """, String.class, oldId)).isEqualTo("SLACK:same-id:WAITING_CONNECTION");
        jdbc.update("""
                INSERT INTO reaction_migration_test.reaction_events
                    (provider, external_event_id, workspace_id, actor_user_id, reaction, status, received_at)
                VALUES ('DISCORD', 'same-id', 'W1', 'U1', 'bulb', 'IGNORED', CURRENT_TIMESTAMP)
                """);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM reaction_migration_test.reaction_events WHERE external_event_id = 'same-id'
                """, Integer.class)).isEqualTo(2);
    }
}
