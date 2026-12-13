CREATE VIEW g_public_profile AS
SELECT u.user_id, u.cid, u.nick, u.first_name, u.last_name, u.acceptance_year, u.locked, a.avatar_uri
FROM g_user u LEFT JOIN g_user_avatar_uri a USING (user_id);

CREATE VIEW g_client_owner_contact AS
SELECT c.client_uid, u.user_id, u.email, u.first_name, u.nick, u.last_name, u.locked
FROM g_client c JOIN g_user u ON u.user_id = c.created_by
WHERE NOT c.official;

CREATE VIEW g_client_summary AS
SELECT c.client_uid, c.pretty_name, c.official, c.created_by, t.en AS description
FROM g_client c JOIN g_text t ON t.text_id = c.description;

CREATE VIEW g_client_consent AS
SELECT c.client_uid, coalesce(u.locked, false) AS owner_locked,
       ARRAY(SELECT s.scope FROM g_client_scope s WHERE s.client_uid = c.client_uid) AS scopes
FROM g_client c LEFT JOIN g_user u ON u.user_id = c.created_by;

CREATE VIEW g_consent_contact AS
SELECT user_id, client_uid, true AS approved FROM g_user_approval
UNION ALL
SELECT user_id, client_uid, false FROM g_withdrawn_client_contact;

CREATE VIEW g_key_group_type AS
SELECT k.api_key_id, k.key_type, t.super_group_type_name, managed.settings_id IS NOT NULL AS managed
FROM g_api_key k
JOIN g_api_key_settings a USING (api_key_id)
JOIN g_api_key_to_super_group_type t USING (settings_id)
LEFT JOIN g_api_key_account_scaffold_requires_managed managed USING (settings_id, super_group_type_name);

CREATE VIEW g_directory_term AS
SELECT s.super_group_id, s.e_name AS parent, s.pretty_name AS parent_pretty, s.super_group_type_name,
       g.group_id, g.e_name, g.pretty_name, g.year_start, g.year_end
FROM g_super_group s JOIN g_group g USING (super_group_id);

CREATE VIEW g_directory_assignment AS
SELECT g.super_group_id, m.group_id, m.user_id, m.post_id, p.post_order, p.email_prefix, t.sv, t.en
FROM g_membership m JOIN g_group g USING (group_id)
JOIN g_post p USING (post_id) JOIN g_text t ON t.text_id = p.post_name;

CREATE VIEW g_client_group_usage AS
SELECT super_group_id, 'CLIENT_AUTHORITIES' AS dependency FROM g_client_authority_super_group
UNION ALL
SELECT super_group_id, 'ONLY_CLIENT_RESTRICTION' FROM g_client_restriction_super_group r
WHERE NOT EXISTS (SELECT 1 FROM g_client_restriction_super_group other
                  WHERE other.restriction_id = r.restriction_id AND other.super_group_id <> r.super_group_id);

CREATE VIEW g_image_reference AS
SELECT avatar_uri AS image_uri FROM g_user_avatar_uri
UNION ALL SELECT avatar_uri FROM g_group_images_uri WHERE avatar_uri IS NOT NULL
UNION ALL SELECT banner_uri FROM g_group_images_uri WHERE banner_uri IS NOT NULL;

CREATE VIEW g_passkey_holder AS
SELECT e.name FROM user_entities e JOIN user_credentials c ON c.user_entity_user_id = e.id;

CREATE OR REPLACE FUNCTION g_delete_unused_description() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    removed_id UUID;
BEGIN
    IF TG_TABLE_NAME = 'g_post' THEN
        removed_id := OLD.post_name;
    ELSE
        removed_id := OLD.description;
    END IF;
    DELETE FROM g_text WHERE text_id = removed_id
        AND NOT EXISTS (SELECT 1 FROM g_client WHERE description = removed_id)
        AND NOT EXISTS (SELECT 1 FROM g_api_key WHERE description = removed_id)
        AND NOT EXISTS (SELECT 1 FROM g_super_group WHERE description = removed_id)
        AND NOT EXISTS (SELECT 1 FROM g_post WHERE post_name = removed_id);
    RETURN NULL;
END;
$$;

CREATE TRIGGER delete_super_group_description AFTER DELETE ON g_super_group
    FOR EACH ROW EXECUTE FUNCTION g_delete_unused_description();

CREATE TRIGGER delete_post_name AFTER DELETE ON g_post
    FOR EACH ROW EXECUTE FUNCTION g_delete_unused_description();
