package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Images on the disk that no account or group uses, for example because saving failed halfway. */
class UnusedImagesTest extends GammaTest {

  private final List<Path> files = new ArrayList<>();

  @AfterEach
  void removeWhatIsLeft() throws IOException {
    for (Path file : files) {
      Files.deleteIfExists(file);
      if (!file.getParent().equals(uploads)) Files.deleteIfExists(file.getParent());
    }
  }

  @Test
  void anOldImageThatNobodyUsesIsRemovedInTwoSteps() throws IOException {
    var unused = file(UUID.randomUUID() + "/file.png", Duration.ofHours(25));

    jobs.queueOrphanedImages();
    assertThat(unused).exists();
    assertThat(queued()).containsExactly(uploads.relativize(unused).toString());

    jobs.removeQueuedImages();
    assertThat(unused.getParent()).doesNotExist();
    assertThat(queued()).isEmpty();
  }

  @Test
  void whatIsUsedNewOrNotAnUploadStays() throws IOException {
    var bob = given.member("bobby");
    var group = given.group("digit-25", given.superGroup("digit", "committee"));
    var old = Duration.ofDays(30);
    var avatar = file(UUID.randomUUID() + "/file.png", old);
    var groupAvatar = file(UUID.randomUUID() + "/file.png", old);
    var banner = file(UUID.randomUUID() + "/file.jpg", old);
    var fresh = file(UUID.randomUUID() + "/file.png", Duration.ofHours(23));
    var inTheRoot = file("stray" + UUID.randomUUID() + ".jpg", old);
    var ofTheOperator = file("backup" + UUID.randomUUID() + "/file.png", old);
    db.update(
        "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,version,created_at,updated_at) VALUES(?,?,0,now(),now())",
        bob.uuid(),
        uploads.relativize(avatar).toString());
    db.update(
        "INSERT INTO g_group_images_uri(group_id,avatar_uri,banner_uri,created_at,updated_at) VALUES(?,?,?,now(),now())",
        group,
        uploads.relativize(groupAvatar).toString(),
        uploads.relativize(banner).toString());

    jobs.queueOrphanedImages();
    jobs.removeQueuedImages();

    assertThat(List.of(avatar, groupAvatar, banner, fresh, inTheRoot, ofTheOperator))
        .allSatisfy(file -> assertThat(file).exists());
  }

  @Test
  void thousandsOfImagesAreLookedUpInBatches() throws IOException {
    for (int i = 0; i < 1001; i++) file(UUID.randomUUID() + "/file.png", Duration.ofDays(2));

    withinQueries(
        3,
        () -> {
          jobs.queueOrphanedImages();
          return null;
        });
    jobs.queueOrphanedImages();

    assertThat(queued()).hasSize(1001);
  }

  @Test
  void aWorkerThatWasOvertakenDoesNotCrossOutTheWork() throws IOException {
    var unused = file(UUID.randomUUID() + "/file.png", Duration.ofDays(2));
    jobs.queueOrphanedImages();
    db.execute(
        """
        CREATE FUNCTION overtake() RETURNS trigger LANGUAGE plpgsql AS '
        BEGIN UPDATE g_image_removal SET retry_after=retry_after+INTERVAL ''1 minute''; RETURN NULL; END'
        """);
    db.execute(
        """
        CREATE TRIGGER overtake AFTER UPDATE ON g_image_removal FOR EACH ROW
        WHEN (pg_trigger_depth()=0) EXECUTE FUNCTION overtake()
        """);
    try {
      jobs.removeQueuedImages();
    } finally {
      db.execute("DROP FUNCTION overtake() CASCADE");
    }

    assertThat(unused).doesNotExist();
    assertThat(queued()).hasSize(1);
    db.update("UPDATE g_image_removal SET retry_after=now()");
    jobs.removeQueuedImages();
    assertThat(queued()).isEmpty();
  }

  private List<String> queued() {
    return db.queryForList("SELECT image_uri FROM g_image_removal", String.class);
  }

  private Path file(String name, Duration age) throws IOException {
    var file = uploads.resolve(name);
    Files.createDirectories(file.getParent());
    Files.write(file, Pictures.png());
    Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(age)));
    files.add(file);
    return file;
  }
}
