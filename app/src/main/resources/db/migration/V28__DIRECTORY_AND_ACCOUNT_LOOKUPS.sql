CREATE FUNCTION g_email_identity(text) RETURNS text LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
    SELECT upper($1 COLLATE "C")
$$;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM g_user GROUP BY g_email_identity(email) HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'Multiple accounts use the same case-insensitive email address'
            USING ERRCODE = '23505', HINT = 'Run operations/check-email-identities.sql and resolve the conflicting accounts before retrying.';
    END IF;
END;
$$;

ALTER TABLE g_user DROP CONSTRAINT g_user_email_key;
CREATE UNIQUE INDEX g_user_email_key ON g_user (g_email_identity(email));

CREATE INDEX g_membership_group ON g_membership (group_id);
CREATE INDEX g_membership_post ON g_membership (post_id);
CREATE INDEX g_group_parent ON g_group (super_group_id);
CREATE INDEX g_user_avatar_owner ON g_user_avatar_uri (user_id);
CREATE INDEX g_group_image_owner ON g_group_images_uri (group_id);
CREATE INDEX g_user_login_cid ON g_user (upper(cid));
CREATE INDEX g_client_owner ON g_client (created_by) WHERE created_by IS NOT NULL;
CREATE INDEX g_user_approval_client ON g_user_approval (client_uid);
