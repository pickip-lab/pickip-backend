ALTER TABLE platform_connection_attempts
    ADD COLUMN flow VARCHAR(20) NOT NULL DEFAULT 'DIRECT',
    ADD COLUMN discord_user_id VARCHAR(20),
    ADD COLUMN discord_guild_ids TEXT,
    ADD COLUMN selected_discord_guild_id VARCHAR(20),
    ADD CONSTRAINT ck_platform_connection_attempts_flow
        CHECK (flow IN ('DIRECT', 'DISCORD_CHOICE', 'DISCORD_MEMBER'));
