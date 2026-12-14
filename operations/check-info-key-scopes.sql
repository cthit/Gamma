WITH visible_memberships AS (
    SELECT DISTINCT s.super_group_type_name
    FROM g_super_group s
    JOIN g_group g USING (super_group_id)
    JOIN g_membership m USING (group_id)
    JOIN g_user u USING (user_id)
    WHERE u.locked IS NOT TRUE
)
SELECT k.api_key_id, k.pretty_name,
       array_agg(v.super_group_type_name ORDER BY v.super_group_type_name) AS excluded_profile_types
FROM g_api_key k CROSS JOIN visible_memberships v
WHERE k.key_type = 'INFO'
  AND NOT EXISTS (
      SELECT 1 FROM g_api_key_settings a
      JOIN g_api_key_to_super_group_type t USING (settings_id)
      WHERE a.api_key_id = k.api_key_id AND t.super_group_type_name = v.super_group_type_name
  )
GROUP BY k.api_key_id, k.pretty_name
ORDER BY k.pretty_name, k.api_key_id;
