package it.chalmers.gamma.images;

import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_AVATAR;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_BANNER;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_UNSPECIFIED;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Picture;
import it.chalmers.gamma.testing.Refused;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class GroupImagesTest extends GammaTest {

  private static final Picture RED = Picture.png(0xff0000);
  private static final Picture GREEN = Picture.gif(0x00ff00);

  private UUID group;
  private GroupPictures member;

  @BeforeEach
  void aGroupWithAMember() {
    var alice = given.member("alice");
    this.group = given.group("digit-25", given.committee("digit"));
    given.membership(alice, this.group, given.post("Chairman"));
    this.member = new GroupPictures(signIn(alice), this.group);
  }

  @Test
  void aMemberGivesTheGroupAnAvatarAndABanner() {
    var avatar = this.member.set(GROUP_IMAGE_KIND_AVATAR, RED);
    var banner = this.member.set(GROUP_IMAGE_KIND_BANNER, GREEN);

    assertThat(RED.isShownBy(served("avatar"))).isTrue();
    assertThat(served("avatar").header("Content-Type")).isEqualTo("image/png");
    assertThat(GREEN.isShownBy(served("banner"))).isTrue();
    assertThat(served("banner").header("Content-Type")).isEqualTo("image/gif");
    var shown = this.member.shown();
    assertThat(shown.getHasAvatar()).isTrue();
    assertThat(shown.getHasBanner()).isTrue();
    assertThat(avatar.getVersion()).matches("[0-9a-f]{16}");
    assertThat(shown.getAvatarVersion()).isEqualTo(avatar.getVersion());
    assertThat(shown.getBannerVersion()).isEqualTo(banner.getVersion());
  }

  @Test
  void theGroupPageAndTheFileUseTheSameImageWithOlderDuplicateRows() {
    var avatar = this.member.set(GROUP_IMAGE_KIND_AVATAR, RED);
    given.images(this.group, "old.png", null);
    db.update("UPDATE g_group_images_uri SET updated_at='2001-01-01' WHERE avatar_uri='old.png'");

    assertThat(this.member.shown().getAvatarVersion()).isEqualTo(avatar.getVersion());
    assertThat(RED.isShownBy(served("avatar"))).isTrue();
  }

  @Test
  void changingTheAvatarCannotBringBackAnOldBanner() {
    this.member.set(GROUP_IMAGE_KIND_AVATAR, RED);
    given.images(this.group, null, "old.jpg");
    db.update("UPDATE g_group_images_uri SET updated_at='2001-01-01' WHERE banner_uri='old.jpg'");
    assertThat(this.member.shown().getHasBanner()).isFalse();

    this.member.set(GROUP_IMAGE_KIND_AVATAR, GREEN);

    assertThat(this.member.shown().getHasBanner()).isFalse();
    assertThat(this.member.shown().getBannerVersion()).isEqualTo(Picture.NO_GROUP_BANNER);
    assertThat(GREEN.isShownBy(served("avatar"))).isTrue();
    assertThat(count("g_group_images_uri WHERE banner_uri='old.jpg' AND avatar_uri IS NULL"))
        .isOne();
  }

  @Test
  void aBannerEditStaysCurrentEvenIfTheOldServerClockWasAhead() {
    this.member.set(GROUP_IMAGE_KIND_AVATAR, RED);
    given.images(this.group, null, "old.jpg");
    db.update(
        """
        UPDATE g_group_images_uri
        SET updated_at=now()+CASE WHEN banner_uri IS NULL THEN interval '2 days' ELSE interval '1 day' END
        """);

    this.member.set(GROUP_IMAGE_KIND_BANNER, GREEN);

    assertThat(RED.isShownBy(served("avatar"))).isTrue();
    assertThat(GREEN.isShownBy(served("banner"))).isTrue();
    this.member.remove(GROUP_IMAGE_KIND_BANNER);
    assertThat(this.member.shown().getHasBanner()).isFalse();
    assertThat(RED.isShownBy(served("avatar"))).isTrue();
  }

  @Test
  void removingAnAbsentAvatarIgnoresOlderImageRows() {
    this.member.set(GROUP_IMAGE_KIND_BANNER, GREEN);
    given.images(this.group, "old.png", null);
    db.update("UPDATE g_group_images_uri SET updated_at='2001-01-01' WHERE avatar_uri='old.png'");
    int before = this.member.shown().getVersion();

    var answer = this.member.remove(GROUP_IMAGE_KIND_AVATAR);

    assertThat(answer.hasGroupVersion()).isFalse();
    assertThat(this.member.shown().getVersion()).isEqualTo(before);
    assertThat(GREEN.isShownBy(served("banner"))).isTrue();
    assertThat(count("g_image_removal")).isZero();
  }

  @Test
  void anOpenEditFormStaysCurrentBecauseTheAnswerHasTheNewVersion() {
    int before = this.member.shown().getVersion();

    int afterUpload = this.member.set(GROUP_IMAGE_KIND_AVATAR, RED).getGroupVersion();
    int afterRemoval = this.member.remove(GROUP_IMAGE_KIND_AVATAR).getGroupVersion();

    assertThat(afterUpload).isEqualTo(before + 1);
    assertThat(afterRemoval).isEqualTo(before + 2);
    assertThat(this.member.shown().getVersion()).isEqualTo(before + 2);
  }

  @Test
  void changingAnImageChangesNothingElse() {
    given.membership(given.lockedMember("bruno"), this.group, given.post("Treasurer"), "Money");
    this.member.set(GROUP_IMAGE_KIND_BANNER, GREEN);
    var memberships = memberships();

    this.member.set(GROUP_IMAGE_KIND_AVATAR, RED);
    this.member.remove(GROUP_IMAGE_KIND_AVATAR);

    assertThat(memberships()).hasSize(2).isEqualTo(memberships);
    assertThat(this.member.shown().getPrettyName()).isEqualTo("digit-25");
    assertThat(this.member.shown().getHasAvatar()).isFalse();
    assertThat(GREEN.isShownBy(served("banner"))).isTrue();
  }

  @Test
  void theImagesOfOtherGroupsStay() {
    var styrit = given.group("styrit-25", given.board("styrit"));
    given.images(styrit, "us.png", "cover.jpg");
    this.member.set(GROUP_IMAGE_KIND_AVATAR, RED);
    this.member.set(GROUP_IMAGE_KIND_BANNER, GREEN);

    this.member.remove(GROUP_IMAGE_KIND_AVATAR);

    assertThat(
            count(
                "g_group_images_uri WHERE group_id=? AND avatar_uri='us.png' AND banner_uri='cover.jpg'",
                styrit))
        .isOne();
  }

  @Test
  void aGroupWithoutImagesHasTheDefaultOnes() throws IOException {
    var avatar = served("avatar");
    var banner = served("banner");

    assertThat(avatar.header("Content-Type")).isEqualTo("image/jpeg");
    assertThat(avatar.header("ETag")).isEqualTo("\"" + Picture.NO_GROUP_AVATAR + "\"");
    assertThat(defaultImage("default_group_avatar.jpg").isShownBy(avatar)).isTrue();
    assertThat(browser().get("/images/group/avatar/default").bytes()).isEqualTo(avatar.bytes());
    assertThat(banner.header("ETag")).isEqualTo("\"" + Picture.NO_GROUP_BANNER + "\"");
    assertThat(defaultImage("default_group_banner.jpg").isShownBy(banner)).isTrue();
    var shown = this.member.shown();
    assertThat(shown.getHasAvatar()).isFalse();
    assertThat(shown.getHasBanner()).isFalse();
    assertThat(shown.getAvatarVersion()).isEqualTo(Picture.NO_GROUP_AVATAR);
    assertThat(shown.getBannerVersion()).isEqualTo(Picture.NO_GROUP_BANNER);
  }

  @ParameterizedTest
  @EnumSource(names = {"GROUP_IMAGE_KIND_AVATAR", "GROUP_IMAGE_KIND_BANNER"})
  void removingAnImageThatIsNotThereChangesNothing(GroupImageKind kind) {
    given.images(given.group("styrit-25", given.board("styrit")), "us.png", "cover.jpg");
    int before = this.member.shown().getVersion();

    var answer = this.member.remove(kind);

    assertThat(answer.getVersion())
        .isEqualTo(
            kind == GROUP_IMAGE_KIND_AVATAR ? Picture.NO_GROUP_AVATAR : Picture.NO_GROUP_BANNER);
    assertThat(answer.hasGroupVersion()).isFalse();
    assertThat(this.member.shown().getVersion()).isEqualTo(before);
  }

  @Test
  void theFileOfAReplacedImageIsDeletedLater() {
    this.member.set(GROUP_IMAGE_KIND_AVATAR, RED);
    String old = Uploads.in(uploads).getFirst();

    this.member.set(GROUP_IMAGE_KIND_AVATAR, GREEN);

    assertThat(db.queryForList("SELECT image_uri FROM g_image_removal", String.class))
        .containsExactly(old);
    assertThat(uploads.resolve(old)).exists();
    jobs.removeQueuedImages();
    assertThat(Uploads.in(uploads)).hasSize(1).doesNotContain(old);
    assertThat(GREEN.isShownBy(served("avatar"))).isTrue();
  }

  @Test
  void anAdminOutsideTheGroupMayChangeItsImages() {
    var admin = new GroupPictures(signIn(given.admin("root")), this.group);

    admin.set(GROUP_IMAGE_KIND_AVATAR, RED);

    assertThat(admin.page().getCanEditImages()).isTrue();
    assertThat(RED.isShownBy(served("avatar"))).isTrue();
  }

  @Test
  void someoneOutsideTheGroupMayNot() {
    var bruno = given.member("bruno");
    given.membership(
        bruno, given.group("styrit-25", given.board("styrit")), given.post("Treasurer"));
    var outsider = new GroupPictures(signIn(bruno), this.group);
    this.member.set(GROUP_IMAGE_KIND_BANNER, GREEN);
    var files = Uploads.in(uploads);

    assertNotAuthorized(refused(() -> outsider.set(GROUP_IMAGE_KIND_AVATAR, RED)));
    assertNotAuthorized(refused(() -> outsider.remove(GROUP_IMAGE_KIND_BANNER)));
    assertNotAuthorized(refused(() -> outsider.remove(GROUP_IMAGE_KIND_AVATAR)));

    assertThat(outsider.page().getCanEditImages()).isFalse();
    assertThat(this.member.page().getCanEditImages()).isTrue();
    assertThat(Uploads.in(uploads)).isEqualTo(files);
    assertThat(this.member.shown().getHasBanner()).isTrue();
    assertThat(this.member.shown().getVersion()).isEqualTo(2);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "digit-25", "00000000-0000-0000-0000-000000000000"})
  void aGroupThatDoesNotExistIsNotFound(String id) {
    var upload = refused(() -> this.member.set(id, GROUP_IMAGE_KIND_AVATAR, RED));
    var removal = refused(() -> this.member.remove(id, GROUP_IMAGE_KIND_AVATAR));

    for (var refused : List.of(upload, removal)) {
      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("Group not found");
    }
  }

  @Test
  void aCallMustSayWhichImageItMeans() {
    var upload = refused(() -> this.member.set(GROUP_IMAGE_KIND_UNSPECIFIED, RED));
    var removal = refused(() -> this.member.remove(GROUP_IMAGE_KIND_UNSPECIFIED));

    for (var refused : List.of(upload, removal)) {
      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).isEqualTo(Map.of("kind", "Choose the avatar or the banner"));
    }
  }

  @Test
  void aFileOverTwoMebibytesIsTooLarge() {
    int limit = 2 * 1024 * 1024;
    this.member.set(GROUP_IMAGE_KIND_BANNER, RED.paddedTo(limit));

    var refused =
        refused(() -> this.member.set(GROUP_IMAGE_KIND_BANNER, GREEN.paddedTo(limit + 1)));

    assertThat(refused.status()).isEqualTo(429);
    assertThat(refused.code()).isEqualTo("resource_exhausted");
    assertThat(refused.text()).isEqualTo("The file is too large. It must be at most 2MB.");
    assertThat(this.member.shown().getVersion()).isEqualTo(2);
    assertThat(served("banner").header("Content-Type")).isEqualTo("image/png");
  }

  @Test
  void aFileThatIsNoPictureIsNotSaved() {
    var text = new Picture("<html>".getBytes());

    var html = refused(() -> this.member.set(GROUP_IMAGE_KIND_AVATAR, text));
    var half = refused(() -> this.member.set(GROUP_IMAGE_KIND_BANNER, RED.paddedTo(20)));

    assertThat(html.code()).isEqualTo("invalid_argument");
    assertThat(html.text())
        .isEqualTo("Failed to upload avatar. Is it a JPG, GIF or PNG of at most 2MB?");
    assertThat(half.code()).isEqualTo("invalid_argument");
    assertThat(half.text())
        .isEqualTo("Failed to upload banner. Is it a JPG, GIF or PNG of at most 2MB?");
    assertThat(Uploads.in(uploads)).isEmpty();
    assertThat(this.member.shown().getVersion()).isEqualTo(1);
  }

  private Page served(String kind) {
    return browser().get("/images/group/" + kind + "/" + this.group);
  }

  private Picture defaultImage(String name) throws IOException {
    return new Picture(Files.readAllBytes(uploads.resolve(name)));
  }

  private List<?> memberships() {
    return db.queryForList("SELECT * FROM g_membership ORDER BY user_id");
  }

  private static void assertNotAuthorized(Refused refused) {
    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(refused.text()).isEqualTo("You are not authorized to view this page.");
  }
}
