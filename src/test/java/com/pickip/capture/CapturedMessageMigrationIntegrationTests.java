package com.pickip.capture;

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
class CapturedMessageMigrationIntegrationTests {
    private static final String SCHEMA = "captured_message_migration_test";

    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @Test
    void v7BackfillsWorkspaceNameOnlyForMatchingOwnerAndConnection() {
        Flyway.configure().dataSource(dataSource).schemas(SCHEMA)
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("6"))
                .load().migrate();

        jdbc.update("""
                INSERT INTO captured_message_migration_test.users
                    (id, status, created_at, updated_at)
                VALUES (1, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
                       (2, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        Long installationId = jdbc.queryForObject("""
                INSERT INTO captured_message_migration_test.platform_installations
                    (provider, external_workspace_id, external_workspace_name,
                     encrypted_credential, status, connected_at)
                VALUES ('SLACK', 'T1', 'Team', 'encrypted', 'CONNECTED', CURRENT_TIMESTAMP)
                RETURNING id
                """, Long.class);
        Long connectionId = jdbc.queryForObject("""
                INSERT INTO captured_message_migration_test.platform_connections
                    (user_id, provider, external_workspace_id, external_workspace_name,
                     external_user_id, installation_id, status, connected_at)
                VALUES (1, 'SLACK', 'T1', 'Team', 'U1', ?, 'DISCONNECTED', CURRENT_TIMESTAMP)
                RETURNING id
                """, Long.class, installationId);
        jdbc.update("""
                INSERT INTO captured_message_migration_test.captured_messages
                    (user_id, connection_id, provider, workspace_id, channel_id, message_ts,
                     message_text, message_created_at, captured_at)
                VALUES (1, ?, 'SLACK', 'T1', 'C1', '1000.000001', 'owned', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
                       (2, ?, 'SLACK', 'T1', 'C1', '1000.000002', 'other', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, connectionId, connectionId);

        Flyway.configure().dataSource(dataSource).schemas(SCHEMA)
                .locations("classpath:db/migration")
                .load().migrate();

        assertThat(jdbc.queryForObject("""
                SELECT workspace_name FROM captured_message_migration_test.captured_messages
                WHERE user_id = 1
                """, String.class)).isEqualTo("Team");
        assertThat(jdbc.queryForObject("""
                SELECT workspace_name FROM captured_message_migration_test.captured_messages
                WHERE user_id = 2
                """, String.class)).isNull();
    }
}
