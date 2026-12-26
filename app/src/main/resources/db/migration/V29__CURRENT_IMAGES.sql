CREATE OR REPLACE VIEW g_public_profile AS
SELECT u.user_id, u.cid, u.nick, u.first_name, u.last_name, u.acceptance_year, u.locked, a.avatar_uri
FROM g_user u
LEFT JOIN LATERAL (
    SELECT avatar_uri FROM g_user_avatar_uri
    WHERE user_id = u.user_id
    ORDER BY updated_at DESC, created_at DESC, version DESC NULLS LAST, avatar_uri COLLATE "C"
    LIMIT 1
) a ON true;

CREATE VIEW g_current_group_images AS
SELECT DISTINCT ON (group_id) group_id, avatar_uri, banner_uri
FROM g_group_images_uri
WHERE group_id IS NOT NULL
ORDER BY group_id, updated_at DESC, created_at DESC, version DESC NULLS LAST,
         avatar_uri COLLATE "C", banner_uri COLLATE "C";
