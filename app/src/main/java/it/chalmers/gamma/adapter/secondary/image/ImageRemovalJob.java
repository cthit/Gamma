package it.chalmers.gamma.adapter.secondary.image;

import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class ImageRemovalJob {
  private static final Logger LOGGER = LoggerFactory.getLogger(ImageRemovalJob.class);
  private static final int SWEEP_BATCH = 500;
  private final JdbcTemplate jdbc;
  private final ImageService images;
  private final ImagePaths paths;

  public ImageRemovalJob(JdbcTemplate jdbc, ImageService images, ImagePaths paths) {
    this.jdbc = jdbc;
    this.images = images;
    this.paths = paths;
  }

  private record Claim(String uri, OffsetDateTime lease) {}

  @Scheduled(fixedDelay = 10000, initialDelay = 1000, scheduler = "imageScheduler")
  @Transactional(propagation = Propagation.NEVER)
  public void removeQueuedImages() {
    var claims =
        jdbc.query(
            """
            WITH due AS (
              SELECT image_uri FROM g_image_removal WHERE retry_after <= now()
              ORDER BY retry_after, image_uri LIMIT 100 FOR UPDATE SKIP LOCKED
            )
            UPDATE g_image_removal r SET retry_after = now() + INTERVAL '5 minutes'
            FROM due WHERE r.image_uri = due.image_uri
            RETURNING r.image_uri, r.retry_after
            """,
            (r, n) ->
                new Claim(
                    r.getString("image_uri"), r.getObject("retry_after", OffsetDateTime.class)));
    for (var claim : claims) {
      try {
        if (!isReferenced(claim.uri())) images.removeImage(new ImageUri(claim.uri()));
        jdbc.update(
            "DELETE FROM g_image_removal WHERE image_uri = ? AND retry_after = ?",
            claim.uri(),
            claim.lease());
      } catch (ImageService.ImageCouldNotBeRemovedException | IllegalArgumentException e) {
        LOGGER.warn("An image could not be removed and remains queued for retry");
      }
    }
  }

  @Scheduled(fixedDelay = 3600000, initialDelay = 60000, scheduler = "imageScheduler")
  public void queueLegacyOrphanImages() {
    Instant before = Instant.now().minus(1, ChronoUnit.DAYS);
    try (var uploads = this.paths.uploadsBefore(before)) {
      var batch = new ArrayList<String>(SWEEP_BATCH);
      for (var upload = uploads.iterator(); upload.hasNext(); ) {
        batch.add(upload.next());
        if (batch.size() == SWEEP_BATCH) queueUnreferenced(batch);
      }
      queueUnreferenced(batch);
    } catch (IOException | UncheckedIOException e) {
      LOGGER.warn("Could not inspect orphan images; the next sweep will retry", e);
    }
  }

  private void queueUnreferenced(List<String> uploads) {
    if (uploads.isEmpty()) return;
    jdbc.update(
        """
        INSERT INTO g_image_removal (image_uri)
        SELECT upload.image_uri FROM unnest(?::text[]) AS upload(image_uri)
        WHERE NOT EXISTS (SELECT 1 FROM g_image_reference r WHERE r.image_uri = upload.image_uri)
        ON CONFLICT DO NOTHING
        """,
        (Object) uploads.toArray(String[]::new));
    uploads.clear();
  }

  private boolean isReferenced(String uri) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM g_image_reference WHERE image_uri = ?)",
            Boolean.class,
            uri));
  }
}
