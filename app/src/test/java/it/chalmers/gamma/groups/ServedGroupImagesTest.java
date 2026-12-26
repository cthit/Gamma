package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.group;
import static it.chalmers.gamma.groups.Requests.removeImage;
import static it.chalmers.gamma.groups.Requests.setImage;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_AVATAR;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_BANNER;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The addresses under /images that show the pictures of groups to everyone. */
class ServedGroupImagesTest extends GammaTest {

  private static final Picture RED = Picture.png(0xff0000);
  private static final Picture BLUE = Picture.jpg(0x0000ff);
  private static final Picture GREEN = Picture.gif(0x00ff00);

  private UUID digit;
  private UUID digit25;
  private Browser signedIn;
  private GroupsServiceRpc groups;

  @BeforeEach
  void digitWithoutImages() {
    this.digit = this.given.superGroup("digit", "committee");
    this.digit25 = this.given.group("digit-25", this.digit);
    this.signedIn = signIn(this.given.admin("alice"));
    this.groups = this.signedIn.rpc(GroupsServiceRpc.class);
  }

  @Test
  void aGroupWithoutImagesShowsTheDefaultOnes() throws Exception {
    var avatar = browser().get("/images/group/avatar/" + digit25);
    var banner = browser().get("/images/group/banner/" + digit25);

    assertThat(avatar.status()).isEqualTo(200);
    assertThat(avatar.header("Content-Type")).isEqualTo("image/jpeg");
    assertThat(avatar.body()).isEqualTo(defaultImage("default_group_avatar.jpg"));
    assertThat(browser().get("/images/group/avatar/default").body()).isEqualTo(avatar.body());
    assertThat(banner.body()).isEqualTo(defaultImage("default_group_banner.jpg"));
  }

  @Test
  void anImageIsServedWithTheTypeOfTheFile() {
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_AVATAR, RED));
    groups.setGroupImage(setImage(digit25, GROUP_IMAGE_KIND_BANNER, GREEN));

    var avatar = browser().get("/images/group/avatar/" + digit25);
    var banner = browser().get("/images/group/banner/" + digit25);

    assertThat(avatar.header("Content-Type")).isEqualTo("image/png");
    assertThat(avatar.body()).isEqualTo(RED.asBody());
    assertThat(banner.header("Content-Type")).isEqualTo("image/gif");
    assertThat(banner.body()).isEqualTo(GREEN.asBody());
  }

  @Test
  void onlyTheAddressOfTheCurrentVersionIsKeptByBrowsers() {
    String version = upload(digit25, GROUP_IMAGE_KIND_AVATAR, RED);
    String address = "/images/group/avatar/" + digit25;

    var current = signedIn.get(address + "?v=" + version);
    var other = signedIn.get(address + "?v=0123456789abcdef");
    var plain = signedIn.get(address);

    assertThat(current.header("Cache-Control")).isEqualTo("max-age=31536000, public, immutable");
    assertThat(other.header("Cache-Control")).isEqualTo("no-cache, public");
    assertThat(other.body()).isEqualTo(RED.asBody());
    assertThat(plain.header("Cache-Control")).isEqualTo("no-cache, public");
    assertThat(plain.header("ETag")).isEqualTo("\"" + version + "\"");
  }

  @Test
  void anAddressWithAVersionAsksSomeoneSignedOutToSignIn() {
    String version = upload(digit25, GROUP_IMAGE_KIND_AVATAR, RED);

    var versioned = browser().get("/images/group/avatar/" + digit25 + "?v=" + version);

    assertThat(versioned.status()).isEqualTo(302);
    assertThat(versioned.location()).isEqualTo("/login");
  }

  @Test
  void anImageWhoseFileIsGoneIsAnError() throws Exception {
    upload(digit25, GROUP_IMAGE_KIND_AVATAR, RED);
    var file = db.queryForObject("SELECT avatar_uri FROM g_group_images_uri", String.class);
    Files.delete(uploads.resolve(file));

    assertThat(browser().get("/images/group/avatar/" + digit25).status()).isEqualTo(500);
  }

  @Test
  void theDefaultAvatarHasOneAddressForAllGroups() {
    String version = groups.getGroup(group(digit25)).getGroup().getAvatarVersion();

    var shared = signedIn.get("/images/group/avatar/default?v=" + version);

    assertThat(shared.header("Cache-Control")).isEqualTo("max-age=31536000, public, immutable");
  }

  @Test
  void anImageThatDidNotChangeIsNotSentAgain() {
    String version = upload(digit25, GROUP_IMAGE_KIND_BANNER, BLUE);
    var returning = browser().with("If-None-Match", "\"" + version + "\"");

    assertThat(returning.get("/images/group/banner/" + digit25).status()).isEqualTo(304);

    upload(digit25, GROUP_IMAGE_KIND_BANNER, RED);

    var changed = returning.get("/images/group/banner/" + digit25);
    assertThat(changed.status()).isEqualTo(200);
    assertThat(changed.body()).isEqualTo(RED.asBody());
  }

  @Test
  void aGroupThatDoesNotExistHasNoImages() {
    assertThat(browser().get("/images/group/avatar/" + UUID.randomUUID()).status()).isEqualTo(500);
    assertThat(browser().get("/images/group/banner/" + UUID.randomUUID()).status()).isEqualTo(500);
    assertThat(browser().get("/images/group/avatar/digit").status()).isEqualTo(400);
  }

  @Test
  void aSuperGroupShowsAnImageOfOneOfItsGroups() {
    upload(
        given.group("styrit-25", given.superGroup("styrit", "board")),
        GROUP_IMAGE_KIND_AVATAR,
        GREEN);
    upload(digit25, GROUP_IMAGE_KIND_AVATAR, RED);
    upload(given.group("digit-24", digit), GROUP_IMAGE_KIND_BANNER, BLUE);

    var avatar = superGroupImage("avatar");
    var banner = superGroupImage("banner");

    assertThat(avatar.body()).isEqualTo(RED.asBody());
    assertThat(avatar.header("Content-Type")).isEqualTo("image/png");
    assertThat(avatar.header("Cache-Control")).isEqualTo("no-store");
    assertThat(avatar.header("ETag")).isNull();
    assertThat(banner.body()).isEqualTo(BLUE.asBody());
  }

  @Test
  void aSuperGroupWhoseGroupsHaveNoImagesShowsTheDefaultOnes() throws Exception {
    upload(digit25, GROUP_IMAGE_KIND_AVATAR, RED);
    groups.removeGroupImage(removeImage(digit25, GROUP_IMAGE_KIND_AVATAR));

    assertThat(superGroupImage("avatar").body())
        .isEqualTo(defaultImage("default_group_avatar.jpg"));
    assertThat(superGroupImage("banner").body())
        .isEqualTo(defaultImage("default_group_banner.jpg"));
  }

  @Test
  void aSuperGroupThatDoesNotExistShowsTheDefaultImages() throws Exception {
    var unknown = browser().get("/images/super-group/avatar/" + UUID.randomUUID());

    assertThat(unknown.status()).isEqualTo(200);
    assertThat(unknown.body()).isEqualTo(defaultImage("default_group_avatar.jpg"));
  }

  private String upload(UUID group, GroupImageKind kind, Picture picture) {
    return groups.setGroupImage(setImage(group, kind, picture)).getVersion();
  }

  private Page superGroupImage(String kind) {
    return browser().get("/images/super-group/" + kind + "/" + digit);
  }

  private String defaultImage(String name) throws IOException {
    return new String(Files.readAllBytes(uploads.resolve(name)), StandardCharsets.UTF_8);
  }
}
