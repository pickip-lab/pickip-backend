ALTER TABLE slack_reaction_events RENAME TO reaction_events;
ALTER TABLE reaction_events RENAME COLUMN slack_event_id TO external_event_id;

ALTER TABLE reaction_events
    ADD COLUMN provider VARCHAR(20) NOT NULL DEFAULT 'SLACK';
ALTER TABLE reaction_events ALTER COLUMN provider DROP DEFAULT;
ALTER TABLE reaction_events
    ADD CONSTRAINT ck_reaction_events_provider
        CHECK (provider IN ('SLACK', 'DISCORD', 'MATTERMOST'));

ALTER TABLE reaction_events DROP CONSTRAINT slack_reaction_events_slack_event_id_key;
ALTER TABLE reaction_events
    ADD CONSTRAINT ux_reaction_events_provider_external_id UNIQUE (provider, external_event_id);

ALTER TABLE reaction_events RENAME CONSTRAINT slack_reaction_events_pkey TO reaction_events_pkey;
ALTER TABLE reaction_events RENAME CONSTRAINT ck_slack_reaction_events_status TO ck_reaction_events_status;
ALTER TABLE reaction_events RENAME CONSTRAINT ck_slack_reaction_events_category TO ck_reaction_events_category;
ALTER TABLE reaction_events DROP CONSTRAINT ck_slack_reaction_events_pending;
ALTER TABLE reaction_events
    ADD CONSTRAINT ck_reaction_events_assigned CHECK (
        status NOT IN ('PENDING', 'PROCESSING', 'WAITING_CONNECTION', 'CAPTURED')
        OR (connection_id IS NOT NULL AND category IS NOT NULL
            AND channel_id IS NOT NULL AND message_ts IS NOT NULL)
    );

ALTER INDEX ix_slack_reaction_events_retry RENAME TO ix_reaction_events_retry;
ALTER INDEX ix_slack_reaction_events_lease RENAME TO ix_reaction_events_lease;
