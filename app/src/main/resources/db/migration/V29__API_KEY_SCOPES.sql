ALTER TABLE g_api_key
    ADD COLUMN restrict_super_group_types BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN directory_settings_version INT NOT NULL DEFAULT 0,
    ADD COLUMN provision_settings_version INT NOT NULL DEFAULT 0;

UPDATE g_api_key SET version = 0 WHERE version IS NULL;

ALTER TABLE g_api_key
    ALTER COLUMN version SET DEFAULT 0,
    ALTER COLUMN version SET NOT NULL;

CREATE TABLE g_api_key_scope (
    api_key_id UUID        NOT NULL REFERENCES g_api_key (api_key_id) ON DELETE CASCADE,
    scope      VARCHAR(64) NOT NULL,
    created_at TIMESTAMP   NOT NULL,
    PRIMARY KEY (api_key_id, scope),
    CONSTRAINT valid_api_key_scope CHECK (
        scope IN (
            'profiles:read',
            'directory:read',
            'super-groups:read',
            'groups:read',
            'memberships:read',
            'allowlist:write',
            'accounts:provision',
            'clients:self'
        )
    )
);

CREATE TABLE g_api_key_directory_super_group_type (
    api_key_id            UUID        NOT NULL REFERENCES g_api_key (api_key_id) ON DELETE CASCADE,
    super_group_type_name VARCHAR(30) NOT NULL REFERENCES g_super_group_type,
    created_at            TIMESTAMP   NOT NULL,
    PRIMARY KEY (api_key_id, super_group_type_name)
);

CREATE TABLE g_api_key_provision_super_group_type (
    api_key_id            UUID        NOT NULL REFERENCES g_api_key (api_key_id) ON DELETE CASCADE,
    super_group_type_name VARCHAR(30) NOT NULL REFERENCES g_super_group_type,
    requires_managed      BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at            TIMESTAMP   NOT NULL,
    PRIMARY KEY (api_key_id, super_group_type_name)
);

-- Backfill scopes from legacy key_type
INSERT INTO g_api_key_scope (api_key_id, scope, created_at)
SELECT k.api_key_id, s.scope, k.created_at
FROM g_api_key k
CROSS JOIN LATERAL (
    SELECT unnest(
        CASE k.key_type
            WHEN 'INFO' THEN ARRAY['profiles:read', 'super-groups:read', 'groups:read', 'memberships:read']
            WHEN 'ACCOUNT_SCAFFOLD' THEN ARRAY['accounts:provision']
            WHEN 'ALLOW_LIST' THEN ARRAY['allowlist:write']
            WHEN 'CLIENT' THEN ARRAY['clients:self', 'super-groups:read', 'groups:read']
            ELSE ARRAY[]::text[]
        END
    ) AS scope
) s;

-- INFO keys stay restricted to their explicitly configured super-group types (empty => none)
UPDATE g_api_key
SET restrict_super_group_types = TRUE
WHERE key_type = 'INFO';

UPDATE g_api_key k
SET directory_settings_version = COALESCE(s.version, 0)
FROM g_api_key_settings s
WHERE s.api_key_id = k.api_key_id AND k.key_type = 'INFO';

UPDATE g_api_key k
SET provision_settings_version = COALESCE(s.version, 0)
FROM g_api_key_settings s
WHERE s.api_key_id = k.api_key_id AND k.key_type = 'ACCOUNT_SCAFFOLD';

INSERT INTO g_api_key_directory_super_group_type (api_key_id, super_group_type_name, created_at)
SELECT DISTINCT s.api_key_id, t.super_group_type_name, t.created_at
FROM g_api_key k
JOIN g_api_key_settings s ON s.api_key_id = k.api_key_id
JOIN g_api_key_to_super_group_type t ON t.settings_id = s.settings_id
WHERE k.key_type = 'INFO';

INSERT INTO g_api_key_provision_super_group_type (api_key_id, super_group_type_name, requires_managed, created_at)
SELECT DISTINCT s.api_key_id, t.super_group_type_name, m.settings_id IS NOT NULL, t.created_at
FROM g_api_key k
JOIN g_api_key_settings s ON s.api_key_id = k.api_key_id
JOIN g_api_key_to_super_group_type t ON t.settings_id = s.settings_id
LEFT JOIN g_api_key_account_scaffold_requires_managed m
    ON m.settings_id = t.settings_id AND m.super_group_type_name = t.super_group_type_name
WHERE k.key_type = 'ACCOUNT_SCAFFOLD';

-- Replace trigger to check clients:self scope instead of legacy key_type
CREATE OR REPLACE FUNCTION g_delete_unowned_client_key() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM g_api_key k
    WHERE k.api_key_id = OLD.api_key_id
      AND EXISTS (
          SELECT 1 FROM g_api_key_scope s
          WHERE s.api_key_id = k.api_key_id AND s.scope = 'clients:self'
      )
      AND NOT EXISTS (SELECT 1 FROM g_client_api_key c WHERE c.api_key_id = OLD.api_key_id);
    RETURN NULL;
END;
$$;

-- Replace legacy g_key_group_type with two focused module projections
DROP VIEW g_key_group_type;

CREATE VIEW g_key_directory_super_group_type AS
SELECT k.api_key_id, t.super_group_type_name
FROM g_api_key k
JOIN g_super_group_type t ON NOT k.restrict_super_group_types
UNION ALL
SELECT k.api_key_id, dt.super_group_type_name
FROM g_api_key k
JOIN g_api_key_directory_super_group_type dt ON dt.api_key_id = k.api_key_id
WHERE k.restrict_super_group_types;

CREATE VIEW g_key_provision_super_group_type AS
SELECT k.api_key_id, pt.super_group_type_name, pt.requires_managed AS managed
FROM g_api_key k
JOIN g_api_key_scope s ON s.api_key_id = k.api_key_id AND s.scope = 'accounts:provision'
JOIN g_api_key_provision_super_group_type pt ON pt.api_key_id = k.api_key_id;

CREATE VIEW g_key_explicit_super_group_type AS
SELECT api_key_id, super_group_type_name FROM g_api_key_directory_super_group_type
UNION
SELECT api_key_id, super_group_type_name FROM g_api_key_provision_super_group_type;

-- Drop legacy tables and column
DROP TABLE g_api_key_account_scaffold_requires_managed;
DROP TABLE g_api_key_to_super_group_type;
DROP TABLE g_api_key_settings;

ALTER TABLE g_api_key DROP COLUMN key_type;
