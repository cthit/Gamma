package it.chalmers.gamma.images;

import it.chalmers.gamma.platform.db.Db;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes the files of images that nothing uses.
 *
 * <p>The database queues an image when its user or group gets another one or is deleted.
 */
@Component
public class ImageRemovalJob {

  private static final Logger LOGGER = LoggerFactory.getLogger(ImageRemovalJob.class);
  private static final int ORPHAN_BATCH_SIZE = 500;

  private final Db db;
  private final ImageStore images;

  ImageRemovalJob(Db db, ImageStore images) {
    this.db = db;
    this.images = images;
  }

  /** {@code retryAfter} tells whether another run took the image since. */
  private record RemovalLease(String uri, Instant expiresAt) {}

  /** Not in a transaction, so that an image that is removed leaves the queue whatever follows. */
  @Scheduled(fixedDelay = 10000, initialDelay = 1000, scheduler = "imageScheduler")
  @Transactional(propagation = Propagation.NEVER)
  public void removeQueued() {
    for (var image : claimDueImages()) {
      try {
        if (!isUsed(image.uri())) this.images.remove(new ImageUri(image.uri()));
        finishIfStillClaimed(image);
      } catch (IOException | IllegalArgumentException e) {
        LOGGER.warn("An image could not be removed and remains queued for retry");
      }
    }
  }

  private void finishIfStillClaimed(RemovalLease image) {
    this.db.update(
        "DELETE FROM g_image_removal WHERE image_uri = ? AND retry_after = ?",
        image.uri(),
        image.expiresAt());
  }

  private List<RemovalLease> claimDueImages() {
    return this.db.list(
        """
        WITH due AS (
          SELECT image_uri FROM g_image_removal WHERE retry_after <= now()
          ORDER BY retry_after, image_uri LIMIT 100 FOR UPDATE SKIP LOCKED
        )
        UPDATE g_image_removal r SET retry_after = now() + INTERVAL '5 minutes'
        FROM due WHERE r.image_uri = due.image_uri
        RETURNING r.image_uri, r.retry_after
        """,
        row -> new RemovalLease(row.text("image_uri"), row.time("retry_after")));
  }

  private boolean isUsed(String uri) {
    return this.db.exists("SELECT 1 FROM g_image_reference WHERE image_uri = ?", uri);
  }

  /** Finds uploads that never got into the queue, such as when Gamma stopped halfway. */
  @Scheduled(fixedDelay = 3600000, initialDelay = 60000, scheduler = "imageScheduler")
  public void queueOrphans() {
    try (var uploads = this.images.uploadsBefore(Instant.now().minus(1, ChronoUnit.DAYS))) {
      var batch = new ArrayList<String>(ORPHAN_BATCH_SIZE);
      for (var upload = uploads.iterator(); upload.hasNext(); ) {
        batch.add(upload.next());
        if (batch.size() == ORPHAN_BATCH_SIZE) queueUnused(batch);
      }
      queueUnused(batch);
    } catch (IOException | UncheckedIOException e) {
      LOGGER.warn("Could not inspect orphan images; the next sweep will retry", e);
    }
  }

  private void queueUnused(List<String> uploads) {
    if (uploads.isEmpty()) return;
    this.db.update(
        """
        INSERT INTO g_image_removal (image_uri)
        SELECT upload.image_uri FROM unnest(CAST(? AS text[])) AS upload (image_uri)
        WHERE NOT EXISTS (SELECT 1 FROM g_image_reference r WHERE r.image_uri = upload.image_uri)
        ON CONFLICT DO NOTHING
        """,
        uploads);
    uploads.clear();
  }
}
