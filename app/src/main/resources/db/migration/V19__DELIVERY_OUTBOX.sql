CREATE TABLE g_notification_outbox (
    delivery_id UUID PRIMARY KEY,
    payload TEXT,
    retry_after TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX g_notification_due ON g_notification_outbox (retry_after)
    WHERE payload IS NOT NULL;
CREATE INDEX g_notification_expiry ON g_notification_outbox (expires_at);

CREATE FUNCTION queue_removed_group_images() RETURNS TRIGGER AS $$
BEGIN
    IF OLD.avatar_uri IS NOT NULL AND
       (TG_OP = 'DELETE' OR OLD.avatar_uri IS DISTINCT FROM NEW.avatar_uri) THEN
        INSERT INTO g_image_removal (image_uri) VALUES (OLD.avatar_uri) ON CONFLICT DO NOTHING;
    END IF;
    IF OLD.banner_uri IS NOT NULL AND
       (TG_OP = 'DELETE' OR OLD.banner_uri IS DISTINCT FROM NEW.banner_uri) THEN
        INSERT INTO g_image_removal (image_uri) VALUES (OLD.banner_uri) ON CONFLICT DO NOTHING;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER queue_removed_group_images
    AFTER DELETE OR UPDATE OF avatar_uri, banner_uri ON g_group_images_uri
    FOR EACH ROW EXECUTE FUNCTION queue_removed_group_images();
