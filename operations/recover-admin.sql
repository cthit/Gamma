\set ON_ERROR_STOP on
BEGIN;
SET LOCAL TIME ZONE 'UTC';
SELECT pg_advisory_xact_lock(7102463);
SELECT u.user_id AS admin_id
FROM g_user u JOIN g_admin_user a USING (user_id)
WHERE u.user_id = :'user_id' AND u.locked IS NOT TRUE
FOR UPDATE OF u, a
\gset

INSERT INTO g_admin_recovery (user_id) VALUES (:'admin_id');
DELETE FROM user_entities WHERE name = :'admin_id';
DELETE FROM g_admin_user WHERE user_id = :'admin_id';
DELETE FROM g_user_totp WHERE user_id = :'admin_id';
DELETE FROM g_user_recovery_key WHERE user_id = :'admin_id';
DELETE FROM g_password_reset WHERE user_id = :'admin_id';
DELETE FROM g_email_change WHERE user_id = :'admin_id';
DELETE FROM g_oauth_authorization WHERE user_id = :'admin_id';
UPDATE g_user
SET password = NULL,
    email_recovery = true,
    email_recovery_requires_verification = false,
    sessions_revoked_at = clock_timestamp(),
    version = coalesce(version, 0) + 1,
    updated_at = clock_timestamp()
WHERE user_id = :'admin_id';
COMMIT;
