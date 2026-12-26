package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.setImage;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The jobs that delete image files, and must never delete one that is shown. */
class UnusedImageFilesTest extends GammaTest {

  private UUID digit25;
  private String avatar;
  private String banner;

  @BeforeEach
  void aGroupWithImages() {
    this.digit25 = this.given.group("digit-25", this.given.superGroup("digit", "committee"));
    var groups = signIn(this.given.admin("alice")).rpc(GroupsServiceRpc.class);
    groups.setGroupImage(
        setImage(this.digit25, GroupImageKind.GROUP_IMAGE_KIND_AVATAR, Picture.png(0xff0000)));
    groups.setGroupImage(
        setImage(this.digit25, GroupImageKind.GROUP_IMAGE_KIND_BANNER, Picture.jpg(0x0000ff)));
    this.avatar = this.db.queryForObject("SELECT avatar_uri FROM g_group_images_uri", String.class);
    this.banner = this.db.queryForObject("SELECT banner_uri FROM g_group_images_uri", String.class);
  }

  @Test
  void aFileThatIsStillShownIsNotDeleted() {
    queue(avatar);
    queue(banner);

    jobs.removeQueuedImages();

    assertThat(uploads.resolve(avatar)).exists();
    assertThat(uploads.resolve(banner)).exists();
    assertThat(queued()).isEmpty();
  }

  @Test
  void aFileThatCannotBeDeletedIsTriedAgainLater() throws Exception {
    String unused = UUID.randomUUID() + "/file.png";
    var obstacle = Files.createDirectories(uploads.resolve(unused)).resolve("obstacle");
    Files.writeString(obstacle, "");
    queue(unused);

    jobs.removeQueuedImages();
    Files.delete(obstacle);
    jobs.removeQueuedImages();

    assertThat(queued()).as("not tried again at once").containsExactly(unused);
    assertThat(uploads.resolve(unused)).exists();

    db.update("UPDATE g_image_removal SET retry_after=now()");
    jobs.removeQueuedImages();

    assertThat(queued()).isEmpty();
    assertThat(uploads.resolve(unused).getParent()).doesNotExist();
  }

  @Test
  void anEntryThatAnotherRunTookOverStaysQueued() throws Exception {
    String unused = store(UUID.randomUUID() + "/file.png", Duration.ZERO);
    queue(unused);

    // The job looks in this table right before it deletes the file.
    try (var lock = hold("SELECT 1")) {
      lock.db().execute("LOCK TABLE g_group_images_uri IN ACCESS EXCLUSIVE MODE");
      var job =
          inBackground(() -> {
            jobs.removeQueuedImages();
            return true;
          });
      lock.awaitWaiter();
      assertThat(
              db.queryForObject("SELECT retry_after > now() FROM g_image_removal", Boolean.class))
          .as("other runs can see that this one has it")
          .isTrue();
      db.update("UPDATE g_image_removal SET retry_after=now() + INTERVAL '1 hour'");
      lock.commit();
      job.answer();
    }

    assertThat(uploads.resolve(unused)).doesNotExist();
    assertThat(queued()).containsExactly(unused);
  }

  @Test
  void onlyOldUploadsThatNothingShowsAreFound() throws Exception {
    var old = Duration.ofHours(25);
    age(avatar, old);
    age(banner, old);
    String orphan = store(UUID.randomUUID() + "/file.png", old);
    String fresh = store(UUID.randomUUID() + "/file.png", Duration.ofHours(23));
    String other = store("kept-by-the-operator/file.png", old);
    String stray = store("stray.png", old);

    jobs.queueOrphanedImages();
    jobs.queueOrphanedImages();

    assertThat(queued()).contains(orphan).doesNotContain(avatar, banner, fresh, other, stray);
    jobs.removeQueuedImages();
    assertThat(uploads.resolve(orphan)).doesNotExist();
  }

  private String store(String name, Duration age) throws IOException {
    var file = uploads.resolve(name);
    Files.createDirectories(file.getParent());
    Files.write(file, Picture.png(0).bytes());
    age(name, age);
    return name;
  }

  private void age(String name, Duration age) throws IOException {
    Files.setLastModifiedTime(uploads.resolve(name), FileTime.from(Instant.now().minus(age)));
  }

  private void queue(String image) {
    db.update("INSERT INTO g_image_removal(image_uri) VALUES(?)", image);
  }

  private List<String> queued() {
    return db.queryForList("SELECT image_uri FROM g_image_removal", String.class);
  }
}
