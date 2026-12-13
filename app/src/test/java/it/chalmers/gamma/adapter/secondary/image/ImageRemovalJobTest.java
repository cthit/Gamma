package it.chalmers.gamma.adapter.secondary.image;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.PostgresTest;
import it.chalmers.gamma.app.image.domain.ImageUri;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.unit.DataSize;

class ImageRemovalJobTest extends PostgresTest {
  @Test
  void filesAreRemovedOutsideTheClaimAndStaleWorkersCannotAcknowledgeAReplacement(
      @TempDir Path directory) {
    db.update(
        "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,created_at,updated_at) VALUES(?, 'active.jpg',now(),now())",
        user.value());
    db.update(
        "INSERT INTO g_image_removal(image_uri) VALUES('active.jpg'), ('removed.jpg'), ('failed.jpg'), ('reclaimed.jpg')");
    var paths = new ImagePaths(directory.toString());
    var seen = new ArrayList<String>();
    var files =
        new LocalImageService(paths, DataSize.ofMegabytes(1)) {
          @Override
          public void removeImage(ImageUri image) throws ImageCouldNotBeRemovedException {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            assertTrue(
                db.queryForObject(
                    "SELECT retry_after>now() FROM g_image_removal WHERE image_uri=?",
                    Boolean.class,
                    image.value()));
            seen.add(image.value());
            if (image.value().equals("failed.jpg")) throw new ImageCouldNotBeRemovedException();
            if (image.value().equals("reclaimed.jpg"))
              db.update(
                  "UPDATE g_image_removal SET retry_after=now()+INTERVAL '10 minutes' WHERE image_uri='reclaimed.jpg'");
          }
        };
    var worker = new ImageRemovalJob(db, files, paths);
    worker.removeQueuedImages();
    worker.removeQueuedImages();
    assertEquals(
        List.of("failed.jpg", "reclaimed.jpg", "removed.jpg"), seen.stream().sorted().toList());
    assertEquals(
        List.of("failed.jpg", "reclaimed.jpg"),
        db.queryForList("SELECT image_uri FROM g_image_removal ORDER BY image_uri", String.class));

    db.execute("UPDATE g_image_removal SET retry_after=now()");
    new ImageRemovalJob(db, new LocalImageService(paths, DataSize.ofMegabytes(1)), paths)
        .removeQueuedImages();
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_image_removal", Integer.class));
  }

  @Test
  void theOrphanSweepChecksUploadsInBatchesAndQueuesOnlyOldUnreferencedFiles(
      @TempDir Path directory) throws IOException {
    var yesterday = FileTime.from(Instant.now().minus(2, ChronoUnit.DAYS));
    var folder = Files.createDirectory(directory.resolve(UUID.randomUUID().toString()));
    var old = new ArrayList<String>();
    for (int i = 0; i < 1201; i++) {
      var file = Files.createFile(folder.resolve(i + ".jpg"));
      Files.setLastModifiedTime(file, yesterday);
      old.add(directory.relativize(file).toString());
    }
    var recent = directory.relativize(Files.createFile(folder.resolve("recent.jpg"))).toString();
    Files.setLastModifiedTime(Files.createFile(directory.resolve("stray.jpg")), yesterday);
    db.update(
        "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,created_at,updated_at) VALUES(?,?,now(),now())",
        user.value(),
        old.removeFirst());
    db.update(
        "INSERT INTO g_group_images_uri(created_at,updated_at,avatar_uri,banner_uri) VALUES(now(),now(),?,?)",
        old.removeFirst(),
        old.removeFirst());
    db.update("INSERT INTO g_image_removal(image_uri) VALUES(?)", old.getFirst());
    var paths = new ImagePaths(directory.toString());
    var worker =
        new ImageRemovalJob(db, new LocalImageService(paths, DataSize.ofMegabytes(1)), paths);
    withinQueries(
        3,
        () -> {
          worker.queueLegacyOrphanImages();
          return true;
        });
    var queued = db.queryForList("SELECT image_uri FROM g_image_removal", String.class);
    assertEquals(old.stream().sorted().toList(), queued.stream().sorted().toList());
    assertFalse(queued.contains(recent));
  }
}
