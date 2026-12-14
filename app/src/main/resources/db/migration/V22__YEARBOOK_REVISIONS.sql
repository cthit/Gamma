CREATE FUNCTION g_version_yearbook_membership() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.alumni_of IS NOT DISTINCT FROM OLD.alumni_of THEN
        RETURN NULL;
    END IF;
    UPDATE g_super_group
    SET version = coalesce(version, 0) + 1, updated_at = clock_timestamp()
    WHERE active_super_group_id IN (OLD.alumni_of, NEW.alumni_of);
    RETURN NULL;
END;
$$;

CREATE TRIGGER version_yearbook_membership
    AFTER INSERT OR DELETE OR UPDATE OF alumni_of ON g_super_group
    FOR EACH ROW EXECUTE FUNCTION g_version_yearbook_membership();
