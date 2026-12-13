CREATE TABLE g_session_cleanup (
    user_id UUID PRIMARY KEY,
    attempts INTEGER NOT NULL DEFAULT 0,
    retry_after TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX g_session_cleanup_due ON g_session_cleanup (retry_after, user_id);
