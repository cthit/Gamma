\set ON_ERROR_STOP on
BEGIN;
SET LOCAL TIME ZONE 'UTC';
SELECT pg_advisory_xact_lock(7102463);
SELECT user_id AS enrolled_id
FROM g_user
WHERE user_id = :'user_id' AND locked IS NOT TRUE
  AND EXISTS (SELECT 1 FROM g_admin_recovery r WHERE r.user_id = g_user.user_id)
  AND EXISTS (
    SELECT 1 FROM user_entities e
    JOIN user_credentials c ON c.user_entity_user_id = e.id
    WHERE e.name = g_user.user_id::text
  )
FOR UPDATE
\gset

INSERT INTO g_admin_user (user_id, created_at) VALUES (:'enrolled_id', clock_timestamp());
DELETE FROM g_user_recovery_key WHERE user_id = :'enrolled_id';
DELETE FROM g_admin_recovery WHERE user_id = :'enrolled_id';
COMMIT;
