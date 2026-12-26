package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.group;
import static it.chalmers.gamma.groups.Requests.removeImage;
import static it.chalmers.gamma.groups.Requests.setImage;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_AVATAR;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_BANNER;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Images that change at the same time as something else in the group. */
class GroupImageRacesTest extends GammaTest {

  private static final Picture RED = Picture.png(0xff0000);
  private static final Picture BLUE = Picture.jpg(0x0000ff);

  private Person bruno;
  private UUID digit25;
  private GroupsServiceRpc groups;

  @BeforeEach
  void brunoIsInDigit() {
    this.bruno = this.given.member("bruno");
    this.digit25 = this.given.group("digit-25", this.given.superGroup("digit", "committee"));
    this.given.membership(this.bruno, this.digit25, this.given.post("Chairman"), "Boss");
    this.groups = signIn(this.bruno).rpc(GroupsServiceRpc.class);
  }

  @Test
  void aMemberRemovedWhileUploadingIsRefusedAndTheirFileDeleted() throws Exception {
    var stored = storedFiles();
    try (var admin = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)) {
      var upload =
          inBackground(() -> groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED)));
      admin.awaitWaiter();
      admin.db().update("DELETE FROM g_membership WHERE user_id=?", bruno.uuid());
      admin.commit();

      assertDenied(refused(upload::answer));
    }
    assertThat(shown().getGroup().getHasAvatar()).isFalse();
    assertThat(shown().getGroup().getVersion()).isEqualTo(1);
    assertThat(storedFiles()).isEqualTo(stored);
  }

  @Test
  void aMemberRemovedWhileRemovingAnImageIsRefused() throws Exception {
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED));
    try (var admin = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)) {
      var removal =
          inBackground(
              () -> groups.removeGroupImage(removeImage(digit25, GROUP_IMAGE_KIND_AVATAR)));
      admin.awaitWaiter();
      admin.db().update("DELETE FROM g_membership WHERE user_id=?", bruno.uuid());
      admin.commit();

      assertDenied(refused(removal::answer));
    }
    assertThat(shown().getGroup().getVersion()).isEqualTo(2);
    assertThat(waitingForRemoval()).isEmpty();
    jobs.removeQueuedImages();
    assertThat(served("avatar")).isEqualTo(RED.asBody());
  }

  @Test
  void aGroupDeletedWhileUploadingIsNotFoundAndTheFileDeleted() throws Exception {
    var stored = storedFiles();
    try (var admin = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)) {
      var upload =
          inBackground(() -> groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_BANNER, RED)));
      admin.awaitWaiter();
      admin.db().update("DELETE FROM g_group WHERE group_id=?", digit25);
      admin.commit();

      assertNotFound(refused(upload::answer));
    }
    assertThat(storedFiles()).isEqualTo(stored);
  }

  @Test
  void anAvatarAndABannerUploadedAtTheSameTimeAreBothKept() throws Exception {
    var other = signIn(bruno).rpc(GroupsServiceRpc.class);
    try (var lock = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)) {
      var avatar =
          inBackground(() -> groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED)));
      var banner =
          inBackground(() -> other.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_BANNER, BLUE)));
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(List.of(avatar.answer().getGroupVersion(), banner.answer().getGroupVersion()))
          .containsExactlyInAnyOrder(2, 3);
    }
    assertThat(served("avatar")).isEqualTo(RED.asBody());
    assertThat(served("banner")).isEqualTo(BLUE.asBody());
  }

  @Test
  void twoAvatarsUploadedAtTheSameTimeEachAnswerWithTheirOwnVersion() throws Exception {
    var other = signIn(bruno).rpc(GroupsServiceRpc.class);
    try (var lock = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)) {
      var first =
          inBackground(() -> groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED)));
      var second =
          inBackground(() -> other.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, BLUE)));
      lock.awaitWaiters(2);
      lock.commit();

      boolean secondIsLast = second.answer().getGroupVersion() > first.answer().getGroupVersion();
      var last = secondIsLast ? second.answer() : first.answer();
      var earlier = secondIsLast ? first.answer() : second.answer();
      assertThat(earlier.getVersion()).isNotEqualTo(last.getVersion());
      assertThat(shown().getGroup().getAvatarVersion()).isEqualTo(last.getVersion());
      assertThat(served("avatar")).isEqualTo((secondIsLast ? BLUE : RED).asBody());
      assertThat(waitingForRemoval()).hasSize(1);
    }
  }

  private GetGroupResponse shown() {
    return groups.getGroup(group(digit25));
  }

  private String served(String kind) {
    return browser().get("/images/group/" + kind + "/" + digit25).body();
  }

  private String storedAvatar() {
    return db.queryForObject("SELECT avatar_uri FROM g_group_images_uri", String.class);
  }

  private List<String> waitingForRemoval() {
    return db.queryForList("SELECT image_uri FROM g_image_removal", String.class);
  }

  private Set<Path> storedFiles() throws IOException {
    try (var files = Files.walk(uploads)) {
      return files.filter(Files::isRegularFile).collect(Collectors.toSet());
    }
  }

  private static void assertDenied(Refused refused) {
    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(refused.text()).isEqualTo("You are not authorized to view this page.");
  }

  private static void assertNotFound(Refused refused) {
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Group not found");
  }
}
