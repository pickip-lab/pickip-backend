CREATE INDEX ix_reaction_events_terminal_retention
    ON reaction_events (received_at, id)
    WHERE status IN ('IGNORED', 'CAPTURED', 'FAILED');

CREATE INDEX ix_reaction_events_wait_retention
    ON reaction_events (received_at, id)
    WHERE status = 'WAITING_CONNECTION';
