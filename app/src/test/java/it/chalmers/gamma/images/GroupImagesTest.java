package it.chalmers.gamma.images;

import static it.chalmers.gamma.images.Pictures.png;
import static it.chalmers.gamma.images.Pictures.pngOfSize;
import static it.chalmers.gamma.images.Pictures.shows;
import static it.chalmers.gamma.images.Pictures.uploaded;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_AVATAR;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_BANNER;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_UNSPECIFIED;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.RemoveGroupImageRequest;
import it.chalmers.gamma.rpc.v1.RemoveGroupImageResponse;
import it.chalmers.gamma.rpc.v1.SetGroupImageRequest;
import it.chalmers.gamma.rpc.v1.SetGroupImageResponse;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The avatar and banner of a group, changed by its members and by admins. */
class GroupImagesTest extends GammaTest {

  private Person alice;
  private UUID group;
  private Browser member;

  @BeforeEach
  void aGroupWithAMember() throws IOException {
    Pictures.deleteUploaded(uploads);
    alice = given.member("alice");
    group = given.group("digit-25", given.superGroup("digit", "committee"));
    given.membership(alice, group, given.post("Chairman"));
    member = signIn(alice);
  }

  @Test
  void aMemberGivesTheGroupAnAvatarAndABanner() {
    var avatar = set(member, GROUP_IMAGE_KIND_AVATAR, png(1));
    var banner = set(member, GROUP_IMAGE_KIND_BANNER, png(2));

    assertThat(shows(browser().get("/images/group/avatar/" + group), png(1))).isTrue();
    assertThat(shows(browser().get("/images/group/banner/" + group), png(2))).isTrue();
    assertThat(browser().get("/images/group/avatar/" + group).header("Content-Type"))
        .isEqualTo("image/png");
    var shown = shown(member).getGroup();
    assertThat(shown.getHasAvatar()).isTrue();
    assertThat(shown.getHasBanner()).isTrue();
    assertThat(shown.getAvatarVersion()).isEqualTo(avatar.getVersion());
    assertThat(shown.getBannerVersion()).isEqualTo(banner.getVersion());
  }

  @Test
  void anOpenEditFormStaysCurrentBecauseTheAnswerHasTheNewVersion() {
    int before = shown(member).getGroup().getVersion();

    int afterUpload = set(member, GROUP_IMAGE_KIND_AVATAR, png(1)).getGroupVersion();
    int afterRemoval = remove(member, GROUP_IMAGE_KIND_AVATAR).getGroupVersion();

    assertThat(afterUpload).isEqualTo(before + 1);
    assertThat(afterRemoval).isEqualTo(before + 2);
    assertThat(shown(member).getGroup().getVersion()).isEqualTo(before + 2);
  }

  @Test
  void changingAnImageChangesNothingElse() {
    var bruno = given.lockedMember("bruno");
    given.membership(bruno, group, given.post("Treasurer"), "Mister Money");
    set(member, GROUP_IMAGE_KIND_BANNER, png(2));
    var memberships = memberships();

    set(member, GROUP_IMAGE_KIND_AVATAR, png(1));
    remove(member, GROUP_IMAGE_KIND_AVATAR);

    assertThat(memberships()).hasSize(2).isEqualTo(memberships);
    assertThat(shown(member).getGroup().getHasAvatar()).isFalse();
    assertThat(shows(browser().get("/images/group/banner/" + group), png(2))).isTrue();
  }

  @Test
  void aGroupWithoutImagesHasTheDefaultOnes() {
    var session = browser().session();

    var avatar = browser().get("/images/group/avatar/" + group);
    var banner = browser().get("/images/group/banner/" + group);

    assertThat(avatar.header("Content-Type")).isEqualTo("image/jpeg");
    assertThat(avatar.header("ETag"))
        .isEqualTo("\"" + session.getDefaultGroupAvatarVersion() + "\"");
    assertThat(avatar.body()).isEqualTo(browser().get("/images/group/avatar/default").body());
    assertThat(banner.header("ETag"))
        .isEqualTo("\"" + session.getDefaultGroupBannerVersion() + "\"");
    assertThat(shown(member).getGroup().getHasAvatar()).isFalse();
    assertThat(shown(member).getGroup().getHasBanner()).isFalse();
  }

  @ParameterizedTest
  @EnumSource(names = {"GROUP_IMAGE_KIND_AVATAR", "GROUP_IMAGE_KIND_BANNER"})
  void removingAnImageThatIsNotThereChangesNothing(GroupImageKind kind) {
    int before = shown(member).getGroup().getVersion();

    var answer = remove(member, kind);

    var session = member.session();
    assertThat(answer.getVersion())
        .isEqualTo(
            kind == GROUP_IMAGE_KIND_AVATAR
                ? session.getDefaultGroupAvatarVersion()
                : session.getDefaultGroupBannerVersion());
    assertThat(answer.hasGroupVersion()).isFalse();
    assertThat(shown(member).getGroup().getVersion()).isEqualTo(before);
  }

  @Test
  void anAdminOutsideTheGroupMayChangeItsImages() {
    var admin = signIn(given.admin("root"));

    set(admin, GROUP_IMAGE_KIND_AVATAR, png(1));

    assertThat(shown(admin).getCanEditImages()).isTrue();
    assertThat(shows(browser().get("/images/group/avatar/" + group), png(1))).isTrue();
  }

  @Test
  void someoneOutsideTheGroupMayNot() {
    var outsider = signIn(given.member("bruno"));
    set(member, GROUP_IMAGE_KIND_BANNER, png(2));
    var files = uploaded(uploads);

    assertNotAuthorized(refused(() -> set(outsider, GROUP_IMAGE_KIND_AVATAR, png(1))));
    assertNotAuthorized(refused(() -> remove(outsider, GROUP_IMAGE_KIND_BANNER)));
    assertNotAuthorized(refused(() -> remove(outsider, GROUP_IMAGE_KIND_AVATAR)));

    assertThat(shown(outsider).getCanEditImages()).isFalse();
    assertThat(shown(member).getCanEditImages()).isTrue();
    assertThat(uploaded(uploads)).isEqualTo(files);
    assertThat(shown(member).getGroup().getHasBanner()).isTrue();
  }

  @Test
  void aMemberRemovedFromTheGroupDuringTheUploadIsRefusedAndTheirFileDeleted() throws Exception {
    set(member, GROUP_IMAGE_KIND_BANNER, png(2));
    var files = uploaded(uploads);

    var refused = refusedWhenRemovedMeanwhile(() -> set(member, GROUP_IMAGE_KIND_AVATAR, png(1)));

    assertNotAuthorized(refused);
    assertThat(uploaded(uploads)).isEqualTo(files);
    assertThat(version()).isEqualTo(2);
    assertThat(shown(member).getGroup().getHasAvatar()).isFalse();
  }

  @Test
  void aMemberRemovedFromTheGroupMeanwhileCannotRemoveAnImage() throws Exception {
    set(member, GROUP_IMAGE_KIND_BANNER, png(2));

    var refused = refusedWhenRemovedMeanwhile(() -> remove(member, GROUP_IMAGE_KIND_BANNER));

    assertNotAuthorized(refused);
    assertThat(version()).isEqualTo(2);
    assertThat(shown(member).getGroup().getHasBanner()).isTrue();
    assertThat(db.queryForList("SELECT * FROM g_image_removal")).isEmpty();
  }

  private Refused refusedWhenRemovedMeanwhile(java.util.concurrent.Callable<?> change)
      throws Exception {
    try (var lock = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", group)) {
      var call = inBackground(change);
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_membership WHERE user_id=?", alice.uuid());
      lock.commit();
      return refused(call::answer);
    }
  }

  @Test
  void anUploadToAGroupThatIsDeletedMeanwhileLeavesNoFile() throws Exception {
    var admin = signIn(given.admin("root"));
    admin.csrf();
    try (var lock = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", group)) {
      var call = inBackground(() -> set(admin, GROUP_IMAGE_KIND_AVATAR, png(1)));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_membership");
      lock.db().update("DELETE FROM g_group");
      lock.commit();

      var refused = refused(call::answer);
      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("Group not found");
    }
    assertThat(uploaded(uploads)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "digit-25", "00000000-0000-0000-0000-000000000000"})
  void aGroupThatDoesNotExistIsNotFound(String id) {
    var groups = member.rpc(GroupsServiceRpc.class);

    var upload =
        refused(() ->
            groups.setGroupImage(
                SetGroupImageRequest.newBuilder()
                    .setGroupId(id)
                    .setKind(GROUP_IMAGE_KIND_AVATAR)
                    .setImage(ByteString.copyFrom(png(1)))
                    .build()));
    var removal =
        refused(() ->
            groups.removeGroupImage(
                RemoveGroupImageRequest.newBuilder()
                    .setGroupId(id)
                    .setKind(GROUP_IMAGE_KIND_AVATAR)
                    .build()));

    for (var refused : List.of(upload, removal)) {
      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("Group not found");
    }
  }

  @Test
  void aCallMustSayWhichImageItMeans() {
    for (var refused :
        List.of(
            refused(() -> set(member, GROUP_IMAGE_KIND_UNSPECIFIED, png(1))),
            refused(() -> remove(member, GROUP_IMAGE_KIND_UNSPECIFIED)))) {
      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).containsEntry("kind", "Choose the avatar or the banner");
    }
  }

  @Test
  void aFileOverTwoMebibytesIsTooLarge() {
    set(member, GROUP_IMAGE_KIND_BANNER, pngOfSize(Pictures.TWO_MEBIBYTES));

    var refused =
        refused(() -> set(member, GROUP_IMAGE_KIND_BANNER, pngOfSize(Pictures.TWO_MEBIBYTES + 1)));

    assertThat(refused.status()).isEqualTo(429);
    assertThat(refused.code()).isEqualTo("resource_exhausted");
    assertThat(refused.text()).isEqualTo("The file is too large. It must be at most 2MB.");
    assertThat(version()).isEqualTo(2);
  }

  @Test
  void aFileThatIsNoPictureIsNotSaved() {
    byte[] broken = java.util.Arrays.copyOf(png(1), 20);

    var html = refused(() -> set(member, GROUP_IMAGE_KIND_AVATAR, "<html>".getBytes()));
    var half = refused(() -> set(member, GROUP_IMAGE_KIND_BANNER, broken));

    assertThat(html.code()).isEqualTo("invalid_argument");
    assertThat(html.text())
        .isEqualTo("Failed to upload avatar. Is it a JPG, GIF or PNG of at most 2MB?");
    assertThat(half.code()).isEqualTo("invalid_argument");
    assertThat(half.text())
        .isEqualTo("Failed to upload banner. Is it a JPG, GIF or PNG of at most 2MB?");
    assertThat(uploaded(uploads)).isEmpty();
    assertThat(version()).isEqualTo(1);
  }

  private static void assertNotAuthorized(Refused refused) {
    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(refused.text()).isEqualTo("You are not authorized to view this page.");
  }

  private SetGroupImageResponse set(Browser browser, GroupImageKind kind, byte[] picture) {
    return browser
        .rpc(GroupsServiceRpc.class)
        .setGroupImage(
            SetGroupImageRequest.newBuilder()
                .setGroupId(group.toString())
                .setKind(kind)
                .setImage(ByteString.copyFrom(picture))
                .build());
  }

  private RemoveGroupImageResponse remove(Browser browser, GroupImageKind kind) {
    return browser
        .rpc(GroupsServiceRpc.class)
        .removeGroupImage(
            RemoveGroupImageRequest.newBuilder()
                .setGroupId(group.toString())
                .setKind(kind)
                .build());
  }

  private GetGroupResponse shown(Browser browser) {
    return browser
        .rpc(GroupsServiceRpc.class)
        .getGroup(GetGroupRequest.newBuilder().setId(group.toString()).build());
  }

  private int version() {
    return db.queryForObject("SELECT version FROM g_group", Integer.class);
  }

  private List<?> memberships() {
    return db.queryForList("SELECT * FROM g_membership ORDER BY user_id");
  }
}
