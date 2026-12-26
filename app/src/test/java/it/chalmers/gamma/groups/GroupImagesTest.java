package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.group;
import static it.chalmers.gamma.groups.Requests.removeImage;
import static it.chalmers.gamma.groups.Requests.roster;
import static it.chalmers.gamma.groups.Requests.setImage;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_AVATAR;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_BANNER;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_UNSPECIFIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.DeleteGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Changing the avatar and the banner of a group. */
class GroupImagesTest extends GammaTest {

  private static final Picture RED = Picture.png(0xff0000);
  private static final Picture BLUE = Picture.jpg(0x0000ff);
  private static final Picture GREEN = Picture.gif(0x00ff00);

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
  void aMemberChangesTheImagesAndNothingElse() {
    given.membership(given.lockedMember("locke"), digit25, given.post("Cashier"), "John");

    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED));
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_BANNER, BLUE));

    assertThat(served("avatar")).isEqualTo(RED.asBody());
    assertThat(served("banner")).isEqualTo(BLUE.asBody());
    var shown = signIn(given.admin("alice")).rpc(GroupsServiceRpc.class).getGroup(group(digit25));
    assertThat(shown.getGroup().getPrettyName()).isEqualTo("digit-25");
    assertThat(roster(shown.getGroup().getMembersList()))
        .containsExactly("bruno: Chairman (Boss)", "locke: Cashier (John)");
  }

  @Test
  void everyChangeAnswersWithTheVersionsOfTheImageAndTheGroup() {
    var defaults = shown().getGroup();

    var set = groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED));

    assertThat(set.getGroupVersion()).isEqualTo(2);
    assertThat(set.getVersion()).matches("[0-9a-f]{16}").isNotEqualTo(defaults.getAvatarVersion());
    assertThat(shown().getGroup().getVersion()).isEqualTo(2);
    assertThat(shown().getGroup().getAvatarVersion()).isEqualTo(set.getVersion());
    assertThat(shown().getGroup().getHasAvatar()).isTrue();
    assertThat(shown().getGroup().getHasBanner()).isFalse();

    var removed = groups.removeGroupImage(removeImage(digit25, GROUP_IMAGE_KIND_AVATAR));

    assertThat(removed.getGroupVersion()).isEqualTo(3);
    assertThat(removed.getVersion()).isEqualTo(defaults.getAvatarVersion());
    assertThat(shown().getGroup().getVersion()).isEqualTo(3);
    assertThat(shown().getGroup().getHasAvatar()).isFalse();
  }

  @Test
  void removingOneImageKeepsTheOther() {
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED));
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_BANNER, BLUE));

    groups.removeGroupImage(removeImage(digit25, GROUP_IMAGE_KIND_AVATAR));

    assertThat(served("banner")).isEqualTo(BLUE.asBody());
    assertThat(shown().getGroup().getHasAvatar()).isFalse();
    assertThat(shown().getGroup().getHasBanner()).isTrue();
  }

  @Test
  void removingAnImageThatIsNotThereChangesNothing() {
    var removed = groups.removeGroupImage(removeImage(digit25, GROUP_IMAGE_KIND_BANNER));

    assertThat(removed.hasGroupVersion()).isFalse();
    assertThat(removed.getVersion()).isEqualTo(shown().getGroup().getBannerVersion());
    assertThat(shown().getGroup().getVersion()).isEqualTo(1);
  }

  @Test
  void anAdminChangesTheImagesOfGroupsTheyAreNotIn() {
    var admin = signIn(given.admin("alice")).rpc(GroupsServiceRpc.class);

    admin.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED));

    assertThat(served("avatar")).isEqualTo(RED.asBody());
  }

  @Test
  void someoneWhoIsNotInTheGroupMayNotChangeItsImages() throws Exception {
    var stored = storedFiles();
    var carl = given.member("carl");
    given.membership(
        carl, given.group("styrit-25", given.superGroup("styrit", "board")), given.post("Cashier"));
    var other = signIn(carl).rpc(GroupsServiceRpc.class);

    var set = refused(() -> other.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED)));
    var remove =
        refused(() -> other.removeGroupImage(removeImage(digit25, GROUP_IMAGE_KIND_AVATAR)));

    assertDenied(set);
    assertDenied(remove);
    assertThat(shown().getGroup().getVersion()).isEqualTo(1);
    assertThat(storedFiles()).isEqualTo(stored);
  }

  @Test
  void theOldFileOfAReplacedImageIsDeletedLater() throws Exception {
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED));
    var old = storedAvatar();

    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, GREEN));

    assertThat(waitingForRemoval()).containsExactly(old);
    assertThat(uploads.resolve(old)).exists();
    jobs.removeQueuedImages();
    assertThat(uploads.resolve(old)).doesNotExist();
    assertThat(served("avatar")).isEqualTo(GREEN.asBody());
  }

  @Test
  void theFilesOfADeletedGroupAreDeletedLater() {
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED));
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_BANNER, BLUE));
    var avatar = storedAvatar();
    var banner = db.queryForObject("SELECT banner_uri FROM g_group_images_uri", String.class);
    var admin = signIn(given.admin("alice")).rpc(GroupsServiceRpc.class);

    admin.deleteGroup(DeleteGroupRequest.newBuilder().setId(digit25.toString()).build());

    assertThat(waitingForRemoval()).containsExactlyInAnyOrder(avatar, banner);
    jobs.removeQueuedImages();
    assertThat(uploads.resolve(avatar)).doesNotExist();
    assertThat(uploads.resolve(banner)).doesNotExist();
  }

  @Test
  void theFileIsStoredAsItIsInAFolderOfItsOwn() throws Exception {
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, BLUE));

    assertThat(storedAvatar()).matches("[0-9a-f-]{36}/file\\.jpg");
    assertThat(Files.readAllBytes(uploads.resolve(storedAvatar()))).isEqualTo(BLUE.bytes());
  }

  @Test
  void onlyRealImagesAreAccepted() throws Exception {
    var stored = storedFiles();
    var text = new Picture("not an image".getBytes(StandardCharsets.UTF_8));
    var halfImage = new Picture(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 1, 2, 3});

    var avatar =
        refused(() -> groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, text)));
    var banner =
        refused(() -> groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_BANNER, halfImage)));

    assertThat(avatar.code()).isEqualTo("invalid_argument");
    assertThat(avatar.text())
        .isEqualTo("Failed to upload avatar. Is it a JPG, GIF or PNG of at most 2MB?");
    assertThat(banner.code()).isEqualTo("invalid_argument");
    assertThat(banner.text())
        .isEqualTo("Failed to upload banner. Is it a JPG, GIF or PNG of at most 2MB?");
    assertThat(shown().getGroup().getVersion()).isEqualTo(1);
    assertThat(storedFiles()).isEqualTo(stored);
  }

  @Test
  void aFileOfTwoMegabytesIsTheLargest() {
    int limit = 2 * 1024 * 1024;

    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED.paddedTo(limit)));
    var refused =
        refused(() ->
            groups.setGroupImage(
                setImage(digit25, GROUP_IMAGE_KIND_AVATAR, BLUE.paddedTo(limit + 1))));

    assertThat(refused.code()).isEqualTo("resource_exhausted");
    assertThat(refused.text()).isEqualTo("The file is too large. It must be at most 2MB.");
    assertThat(shown().getGroup().getVersion()).isEqualTo(2);
    assertThat(storedAvatar()).endsWith(".png");
  }

  @Test
  void theKindOfImageMustBeChosen() {
    var kind = GROUP_IMAGE_KIND_UNSPECIFIED;

    var set = refused(() -> groups.setGroupImage(setImage(digit25, kind, RED)));
    var remove = refused(() -> groups.removeGroupImage(removeImage(digit25, kind)));

    assertThat(set.fields()).containsExactly(entry("kind", "Choose the avatar or the banner"));
    assertThat(remove.fields()).containsExactly(entry("kind", "Choose the avatar or the banner"));
  }

  @Test
  void aGroupThatDoesNotExistIsNotFound() {
    var unknown = UUID.randomUUID();
    var avatar = GROUP_IMAGE_KIND_AVATAR;

    assertNotFound(refused(() -> groups.setGroupImage(setImage(unknown, avatar, RED))));
    assertNotFound(refused(() -> groups.removeGroupImage(removeImage(unknown, avatar))));
    assertNotFound(
        refused(() ->
            groups.setGroupImage(
                setImage(unknown, avatar, RED).toBuilder().setGroupId("digit-25").build())));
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
