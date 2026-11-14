ALTER TABLE captured_messages
    ADD COLUMN workspace_name VARCHAR(255);

UPDATE captured_messages AS message
SET workspace_name = connection.external_workspace_name
FROM platform_connections AS connection
WHERE message.connection_id = connection.id
  AND message.user_id = connection.user_id
  AND message.provider = connection.provider
  AND message.workspace_id = connection.external_workspace_id;
