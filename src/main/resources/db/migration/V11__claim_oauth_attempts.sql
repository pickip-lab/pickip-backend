ALTER TABLE social_login_attempts ADD COLUMN claimed_at TIMESTAMPTZ;
ALTER TABLE platform_connection_attempts ADD COLUMN claimed_at TIMESTAMPTZ;
