ALTER TABLE g_super_group
    ADD COLUMN active_super_group_id UUID GENERATED ALWAYS AS
        (CASE WHEN lower(super_group_type_name) <> 'alumni' THEN super_group_id END) STORED,
    ADD CONSTRAINT active_super_group_key UNIQUE (active_super_group_id),
    ADD COLUMN alumni_of UUID,
    ADD COLUMN dismissed_alumni_of UUID REFERENCES g_super_group (active_super_group_id)
        ON DELETE SET NULL ON UPDATE SET NULL,
    ADD CONSTRAINT alumni_source CHECK (alumni_of IS NULL OR
        (lower(super_group_type_name) = 'alumni' AND alumni_of <> super_group_id)),
    ADD CONSTRAINT alumni_target FOREIGN KEY (alumni_of)
        REFERENCES g_super_group (active_super_group_id) ON DELETE SET NULL ON UPDATE SET NULL;

CREATE INDEX g_super_group_alumni_of ON g_super_group (alumni_of) WHERE alumni_of IS NOT NULL;

CREATE VIEW g_alumni_suggestion AS
WITH active_names AS (
    SELECT active_super_group_id AS id, lower(btrim(pretty_name, E' \t\n\r\f')) AS base
    FROM g_super_group
    WHERE active_super_group_id IS NOT NULL
    UNION
    SELECT g.super_group_id, lower(btrim(g.pretty_name, E' \t\n\r\f'))
    FROM g_group g
    JOIN g_super_group s ON s.active_super_group_id = g.super_group_id
    WHERE g.year_start IS NOT NULL
)
SELECT alumni.super_group_id AS alumni_id, (array_agg(DISTINCT candidate.id))[1] AS current_id,
       count(*) AS terms, min(history.year_start) AS first_year,
       max(coalesce(history.year_end, history.year_start)) AS last_year,
       array_agg(DISTINCT btrim(history.pretty_name, E' \t\n\r\f')) AS names
FROM g_super_group alumni
JOIN g_group history ON history.super_group_id = alumni.super_group_id
LEFT JOIN active_names candidate
    ON history.year_start IS NOT NULL
   AND candidate.base = nullif(lower(btrim(history.pretty_name, E' \t\n\r\f')), '')
WHERE lower(alumni.super_group_type_name) = 'alumni' AND alumni.alumni_of IS NULL
GROUP BY alumni.super_group_id
HAVING bool_and(candidate.id IS NOT NULL) AND count(DISTINCT candidate.id) = 1;

CREATE FUNCTION g_version_alumni_unlink() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.version := coalesce(OLD.version, 0) + 1;
    NEW.updated_at := clock_timestamp();
    RETURN NEW;
END;
$$;

CREATE TRIGGER g_version_alumni_unlink
    BEFORE UPDATE OF alumni_of ON g_super_group
    FOR EACH ROW
    WHEN (OLD.alumni_of IS NOT NULL AND NEW.alumni_of IS NULL
          AND NEW.version IS NOT DISTINCT FROM OLD.version)
    EXECUTE FUNCTION g_version_alumni_unlink();
