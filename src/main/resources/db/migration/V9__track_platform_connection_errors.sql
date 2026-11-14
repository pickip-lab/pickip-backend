ALTER TABLE platform_installations
    ADD COLUMN error_code VARCHAR(100),
    ADD COLUMN error_at TIMESTAMPTZ;

ALTER TABLE platform_connections
    ADD COLUMN error_code VARCHAR(100),
    ADD COLUMN error_at TIMESTAMPTZ;

-- ERROR retains the Slack actor reservation until the owner disconnects.
DROP INDEX ux_platform_connections_active_actor;
CREATE UNIQUE INDEX ux_platform_connections_active_actor
    ON platform_connections (provider, external_workspace_id, external_user_id)
    WHERE status IN ('CONNECTED', 'ERROR');

DROP INDEX ix_platform_connections_event_owner;
CREATE INDEX ix_platform_connections_event_owner
    ON platform_connections (provider, external_workspace_id, external_user_id)
    WHERE status IN ('CONNECTED', 'ERROR');

ALTER TABLE slack_reaction_events DROP CONSTRAINT ck_slack_reaction_events_status;
ALTER TABLE slack_reaction_events ADD CONSTRAINT ck_slack_reaction_events_status
    CHECK (status IN ('PENDING', 'PROCESSING', 'WAITING_CONNECTION', 'CAPTURED', 'IGNORED', 'FAILED'));
