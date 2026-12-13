DELETE FROM g_api_key_account_scaffold_requires_managed m
WHERE NOT EXISTS (
    SELECT 1 FROM g_api_key_to_super_group_type t
    WHERE t.settings_id = m.settings_id AND t.super_group_type_name = m.super_group_type_name
);

ALTER TABLE g_api_key_account_scaffold_requires_managed
    ADD CONSTRAINT managed_type_must_be_selected
    FOREIGN KEY (settings_id, super_group_type_name)
    REFERENCES g_api_key_to_super_group_type ON DELETE CASCADE;

DO $$
DECLARE
    existing name;
BEGIN
    FOR existing IN
        SELECT conname FROM pg_constraint
        WHERE contype = 'f'
          AND conrelid = 'g_api_key_to_super_group_type'::regclass
          AND confrelid = 'g_api_key_settings'::regclass
    LOOP
        EXECUTE format('ALTER TABLE g_api_key_to_super_group_type DROP CONSTRAINT %I', existing);
    END LOOP;
END;
$$;

ALTER TABLE g_api_key_to_super_group_type
    ADD CONSTRAINT selected_type_settings FOREIGN KEY (settings_id)
        REFERENCES g_api_key_settings ON DELETE CASCADE;

CREATE FUNCTION g_delete_unused_description() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM g_text WHERE text_id = OLD.description
        AND NOT EXISTS (SELECT 1 FROM g_client WHERE description = OLD.description)
        AND NOT EXISTS (SELECT 1 FROM g_api_key WHERE description = OLD.description)
        AND NOT EXISTS (SELECT 1 FROM g_super_group WHERE description = OLD.description)
        AND NOT EXISTS (SELECT 1 FROM g_post WHERE post_name = OLD.description);
    RETURN NULL;
END;
$$;

CREATE TRIGGER delete_client_description AFTER DELETE ON g_client
    FOR EACH ROW EXECUTE FUNCTION g_delete_unused_description();

CREATE TRIGGER delete_key_description AFTER DELETE ON g_api_key
    FOR EACH ROW EXECUTE FUNCTION g_delete_unused_description();

CREATE FUNCTION g_delete_unowned_client_key() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM g_api_key WHERE api_key_id = OLD.api_key_id AND key_type = 'CLIENT'
        AND NOT EXISTS (SELECT 1 FROM g_client_api_key WHERE api_key_id = OLD.api_key_id);
    RETURN NULL;
END;
$$;

CREATE TRIGGER delete_unowned_client_key AFTER DELETE ON g_client_api_key
    FOR EACH ROW EXECUTE FUNCTION g_delete_unowned_client_key();

DELETE FROM g_api_key k WHERE k.key_type = 'CLIENT'
    AND NOT EXISTS (SELECT 1 FROM g_client_api_key c WHERE c.api_key_id = k.api_key_id);
