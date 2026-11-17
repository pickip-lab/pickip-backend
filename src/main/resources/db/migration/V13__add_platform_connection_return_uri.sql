ALTER TABLE platform_connection_attempts
    ADD COLUMN return_uri VARCHAR(2048);

UPDATE platform_connection_attempts
SET return_uri = 'pickip://platform/callback'
WHERE return_uri IS NULL;

ALTER TABLE platform_connection_attempts
    ALTER COLUMN return_uri SET NOT NULL;
