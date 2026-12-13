ALTER TABLE g_user ADD COLUMN session_generation BIGINT NOT NULL DEFAULT 0;
ALTER TABLE g_user_recovery_key ADD COLUMN session_generation BIGINT NOT NULL DEFAULT 0;
ALTER TABLE g_password_reset ADD COLUMN session_generation BIGINT NOT NULL DEFAULT 0;

DELETE FROM g_password_reset r USING g_user u
WHERE r.user_id = u.user_id AND (u.locked OR r.created_at <= u.sessions_revoked_at);

CREATE TABLE g_oauth_authorization (
    authorization_id TEXT PRIMARY KEY,
    revision UUID NOT NULL,
    user_id UUID NOT NULL REFERENCES g_user ON DELETE CASCADE,
    client_uid UUID NOT NULL REFERENCES g_client ON DELETE CASCADE,
    token_hashes TEXT[] NOT NULL,
    payload BYTEA NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX g_oauth_authorization_user_client ON g_oauth_authorization (user_id, client_uid);
CREATE INDEX g_oauth_authorization_client ON g_oauth_authorization (client_uid);
CREATE INDEX g_oauth_authorization_expiry ON g_oauth_authorization (expires_at);
CREATE INDEX g_oauth_authorization_tokens ON g_oauth_authorization USING GIN (token_hashes);

CREATE FUNCTION g_revoke_user_authorizations() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.session_generation := OLD.session_generation + 1;
    NEW.sessions_revoked_at := greatest(OLD.sessions_revoked_at, NEW.sessions_revoked_at);
    DELETE FROM g_password_reset WHERE user_id = NEW.user_id;
    DELETE FROM g_oauth_authorization WHERE user_id = NEW.user_id;
    RETURN NEW;
END;
$$;

CREATE TRIGGER revoke_user_authorizations BEFORE UPDATE OF sessions_revoked_at ON g_user
    FOR EACH ROW
    EXECUTE FUNCTION g_revoke_user_authorizations();

CREATE TABLE g_oauth_upgrade (
    pending BOOLEAN PRIMARY KEY CHECK (pending),
    deadline TIMESTAMPTZ NOT NULL
);

INSERT INTO g_oauth_upgrade VALUES (true, now() + INTERVAL '1 hour');
