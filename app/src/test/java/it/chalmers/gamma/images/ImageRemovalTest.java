package it.chalmers.gamma.images;

import static it.chalmers.gamma.images.Pictures.png;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.DeleteGroupRequest;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Files that nothing refers to any more are queued in the database and deleted by a job. */
class ImageRemovalTest extends GammaTest {

  @BeforeEach
  @AfterEach
  void noUploads() throws IOException {
    Pictures.deleteUploaded(uploads);
  }

  @Test
  void theFilesOfADeletedGroupAreQueuedAndThenDeleted() throws IOException {
    var group = given.group("digit-25", given.superGroup("digit", "committee"));
    String avatar = upload();
    String banner = upload();
    db.update(
        "INSERT INTO g_group_images_uri(group_id,avatar_uri,banner_uri,created_at,updated_at) VALUES(?,?,?,now(),now())",
        group,
        avatar,
        banner);

    signIn(given.admin("root"))
        .rpc(GroupsServiceRpc.class)
        .deleteGroup(DeleteGroupRequest.newBuilder().setId(group.toString()).build());

    assertThat(queued()).containsExactlyInAnyOrder(avatar, banner);
    assertThat(uploads.resolve(avatar)).exists();
    jobs.removeQueuedImages();
    assertThat(queued()).isEmpty();
    assertThat(uploads.resolve(avatar).getParent()).doesNotExist();
    assertThat(uploads.resolve(banner).getParent()).doesNotExist();
  }

  @Test
  void theAvatarOfADeletedAccountIsDeleted() throws IOException {
    var alice = given.member("alice");
    String avatar = upload();
    avatarOf(alice.uuid(), avatar);

    signIn(alice)
        .rpc(AccountDeletionServiceRpc.class)
        .deleteAccount(DeleteAccountRequest.newBuilder().setPassword(Given.PASSWORD).build());
    jobs.removeQueuedImages();

    assertThat(uploads.resolve(avatar)).doesNotExist();
    assertThat(queued()).isEmpty();
  }

  @Test
  void anImageIsQueuedOnlyIfTheChangeIsKept() throws Exception {
    var alice = given.member("alice");
    String avatar = upload();
    avatarOf(alice.uuid(), avatar);

    try (var transaction = hold("SELECT 1")) {
      transaction.db().update("DELETE FROM g_user_avatar_uri");
    }

    assertThat(queued()).isEmpty();
    db.update("DELETE FROM g_user_avatar_uri");
    assertThat(queued()).containsExactly(avatar);
  }

  @Test
  void aFileThatIsUsedAgainIsKept() throws IOException {
    String image = upload();
    avatarOf(given.member("alice").uuid(), image);
    queue(image);

    jobs.removeQueuedImages();

    assertThat(uploads.resolve(image)).exists();
    assertThat(queued()).isEmpty();
  }

  @Test
  void aFileThatIsAlreadyGoneIsDone() {
    queue(UUID.randomUUID() + "/file.png");

    jobs.removeQueuedImages();

    assertThat(queued()).isEmpty();
  }

  @Test
  void aFileThatCannotBeDeletedIsTriedAgainAfterFiveMinutes() throws IOException {
    String image = upload();
    var blocked = uploads.resolve(image);
    Files.delete(blocked);
    Files.createDirectories(blocked.resolve("something in the way"));
    queue(image);

    jobs.removeQueuedImages();
    Files.delete(blocked.resolve("something in the way"));
    jobs.removeQueuedImages();

    assertThat(queued()).containsExactly(image);
    assertThat(blocked).as("not tried again at once").exists();
    assertThat(
            db.queryForObject(
                "SELECT retry_after BETWEEN now()+interval '4 min' AND now()+interval '5 min' FROM g_image_removal",
                Boolean.class))
        .isTrue();

    db.update("UPDATE g_image_removal SET retry_after=now()");
    jobs.removeQueuedImages();
    assertThat(queued()).isEmpty();
    assertThat(blocked).doesNotExist();
  }

  @Test
  void aFileOutsideTheUploadFolderIsNeverDeleted() throws IOException {
    var outside = Files.write(uploads.resolveSibling("outside.png"), png(1));
    try {
      queue("../outside.png");

      jobs.removeQueuedImages();

      assertThat(outside).exists();
      assertThat(queued()).as("kept, since it was not done").containsExactly("../outside.png");
    } finally {
      Files.delete(outside);
    }
  }

  @Test
  void oneFailureDoesNotStopTheOthers() throws IOException {
    String image = upload();
    queue("../outside.png");
    queue("not an image");
    queue(image);

    jobs.removeQueuedImages();

    assertThat(uploads.resolve(image)).doesNotExist();
    assertThat(queued()).containsExactlyInAnyOrder("../outside.png", "not an image");
  }

  @Test
  void aWorkerHoldsNoLockWhileItDeletesAndCannotFinishWhatAnotherTookOver() throws Exception {
    String image = upload();
    queue(image);

    try (var lock = hold("SELECT 1")) {
      lock.db().execute("LOCK TABLE g_user_avatar_uri IN ACCESS EXCLUSIVE MODE");
      var worker =
          inBackground(() -> {
            jobs.removeQueuedImages();
            return "done";
          });
      lock.awaitWaiter();
      assertThat(db.queryForObject("SELECT retry_after>now() FROM g_image_removal", Boolean.class))
          .as("others see that someone is working on it")
          .isTrue();
      db.update("UPDATE g_image_removal SET retry_after=now()+interval '10 minutes'");
      lock.commit();
      worker.answer();
    }

    assertThat(queued()).as("the lease is not the worker's any more").containsExactly(image);
    db.update("UPDATE g_image_removal SET retry_after=now()");
    jobs.removeQueuedImages();
    assertThat(queued()).isEmpty();
  }

  @Test
  void aHundredFilesAreRemovedAtATime() {
    db.update(
        "INSERT INTO g_image_removal(image_uri) SELECT n||'/file.png' FROM generate_series(1,101) n");

    jobs.removeQueuedImages();
    assertThat(queued()).hasSize(1);

    jobs.removeQueuedImages();
    assertThat(queued()).isEmpty();
  }

  @Test
  void anOldFileThatNothingRefersToIsAnOrphan() throws IOException {
    String orphan = age(upload(), Duration.ofHours(25));

    jobs.queueOrphanedImages();

    assertThat(queued()).containsExactly(orphan);
    jobs.removeQueuedImages();
    assertThat(uploads.resolve(orphan)).doesNotExist();
  }

  @Test
  void aFileFromTheLastDayMayBeAnUploadThatIsNotFinished() throws IOException {
    age(upload(), Duration.ofHours(23));

    jobs.queueOrphanedImages();

    assertThat(queued()).isEmpty();
  }

  @Test
  void onlyFilesThatWereUploadedCanBeOrphans() throws IOException {
    var folder = uploads.resolve(UUID.randomUUID().toString());
    for (var file :
        List.of(
            uploads.resolve("stray.jpg"),
            uploads.resolve("our own folder/logo.png"),
            folder.resolve("deeper/file.png"))) {
      Files.createDirectories(file.getParent());
      Files.write(file, png(1));
      age(uploads.relativize(file).toString(), Duration.ofDays(2));
    }

    jobs.queueOrphanedImages();

    assertThat(queued()).isEmpty();
    assertThat(uploads.resolve("default_user_avatar.jpg")).exists();
  }

  @Test
  void aThousandFilesAreCheckedWithAFewQueries() throws IOException {
    var folder = Files.createDirectory(uploads.resolve(UUID.randomUUID().toString()));
    var old = new ArrayList<String>();
    for (int i = 0; i < 1201; i++) {
      Files.createFile(folder.resolve(i + ".jpg"));
      old.add(age(folder.getFileName() + "/" + i + ".jpg", Duration.ofDays(2)));
    }
    avatarOf(given.member("alice").uuid(), old.removeFirst());
    db.update(
        "INSERT INTO g_group_images_uri(avatar_uri,banner_uri,created_at,updated_at) VALUES(?,?,now(),now())",
        old.removeFirst(),
        old.removeFirst());
    queue(old.getFirst());

    withinQueries(
        3,
        () -> {
          jobs.queueOrphanedImages();
          return true;
        });

    assertThat(queued()).containsExactlyInAnyOrderElementsOf(old);
  }

  private String upload() throws IOException {
    String uri = UUID.randomUUID() + "/file.png";
    Files.createDirectory(uploads.resolve(uri).getParent());
    Files.write(uploads.resolve(uri), png(1));
    return uri;
  }

  private String age(String uri, Duration age) throws IOException {
    Path file = uploads.resolve(uri);
    Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(age)));
    return uri;
  }

  private void avatarOf(UUID user, String uri) {
    db.update(
        "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,created_at,updated_at) VALUES(?,?,now(),now())",
        user,
        uri);
  }

  private void queue(String uri) {
    db.update("INSERT INTO g_image_removal(image_uri) VALUES(?)", uri);
  }

  private List<String> queued() {
    return db.queryForList("SELECT image_uri FROM g_image_removal", String.class);
  }
}
