package it.chalmers.gamma.images;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Picture;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** How images are cached, and which image a super group shows. */
class ImageServingTest extends GammaTest {

  private static final String FOREVER = "max-age=31536000, public, immutable";
  private static final String ASK_EVERY_TIME = "no-cache, public";

  private UUID superGroup;
  private UUID group;

  @BeforeEach
  void aGroup() {
    superGroup = given.superGroup("digit", "committee");
    group = given.group("digit-25", superGroup);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/images/user/avatar/", "/images/group/avatar/", "/images/group/banner/"})
  void anImageIsKeptForeverOnlyUnderItsOwnVersion(String path) {
    var alice = signIn(given.member("alice"));
    String url = path + group;
    String tag = alice.get(url).header("ETag");
    String version = tag.replace("\"", "");

    assertThat(alice.get(url).header("Cache-Control")).isEqualTo(ASK_EVERY_TIME);
    assertThat(alice.get(url + "?v=another").header("Cache-Control")).isEqualTo(ASK_EVERY_TIME);
    assertThat(alice.get(url + "?v=" + version).header("Cache-Control")).isEqualTo(FOREVER);
    assertThat(alice.get(url + "?v=" + version).header("ETag")).isEqualTo(tag);
  }

  @Test
  void anUploadedImageIsKeptForeverUntilTheNextUploadHasAnotherVersion() throws IOException {
    uploads(group, Picture.png(1), null);
    var alice = signIn(given.member("alice"));
    String url = "/images/group/avatar/" + group;
    String version = alice.get(url).header("ETag").replace("\"", "");

    var current = alice.get(url + "?v=" + version);
    var outdated = alice.get(url + "?v=0123456789abcdef");

    assertThat(current.header("Cache-Control")).isEqualTo(FOREVER);
    assertThat(outdated.header("Cache-Control")).isEqualTo(ASK_EVERY_TIME);
    assertThat(Picture.png(1).isShownBy(outdated)).isTrue();
  }

  @Test
  void theDefaultAvatarHasAnAddressOfItsOwn() {
    var alice = signIn(given.member("alice"));
    String version = alice.session().getDefaultGroupAvatarVersion();

    assertThat(alice.get("/images/group/avatar/default").header("Cache-Control"))
        .isEqualTo(ASK_EVERY_TIME);
    assertThat(alice.get("/images/group/avatar/default?v=" + version).header("Cache-Control"))
        .isEqualTo(FOREVER);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/images/user/avatar/", "/images/group/avatar/", "/images/group/banner/"})
  void imagesArePublicButNotTheirAddressesWithAVersion(String path) {
    assertThat(get(path + group).status()).isEqualTo(200);

    var versioned = get(path + group + "?v=anything");

    assertThat(versioned.status()).isEqualTo(302);
    assertThat(versioned.location()).isEqualTo("/login");
  }

  /** These are in addresses that browsers keep for a year. */
  @Test
  void theVersionOfAnImageStaysTheSameBetweenReleases() {
    var session = browser().session();

    assertThat(session.getDefaultUserAvatarVersion()).isEqualTo("c6c60ff46dd73eb4");
    assertThat(session.getDefaultGroupAvatarVersion()).isEqualTo("b7d29d057a6e9c48");
    assertThat(session.getDefaultGroupBannerVersion()).isEqualTo("06ce0d11c2e7bfc2");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/images/user/avatar/", "/images/group/avatar/", "/images/group/banner/"})
  void aBrowserThatHasTheImageIsNotSentItAgain(String path) {
    String url = path + group;
    String tag = get(url).header("ETag");
    var browser = browser();

    var same = browser.send(browser.request(url).header("If-None-Match", tag).build());
    var changed = browser.send(browser.request(url).header("If-None-Match", "\"old\"").build());

    assertThat(same.status()).isEqualTo(304);
    assertThat(same.body()).isEmpty();
    assertThat(same.header("ETag")).isEqualTo(tag);
    assertThat(changed.status()).isEqualTo(200);
  }

  @Test
  void anImageStartsNoSession() {
    assertThat(get("/images/group/avatar/" + group).headers().allValues("Set-Cookie")).isEmpty();
    assertThat(redis.keys("*")).isEmpty();
  }

  @Test
  void aSuperGroupShowsAnImageOfAnyOfItsGroups() throws IOException {
    var other = given.group("digit-24", superGroup);
    uploads(group, Picture.png(1), null);
    uploads(other, Picture.png(2), Picture.png(3));

    var avatars = new HashSet<String>();
    for (int i = 0; i < 40; i++)
      avatars.add(get("/images/super-group/avatar/" + superGroup).body());

    assertThat(avatars).hasSize(2);
    assertThat(Picture.png(3).isShownBy(get("/images/super-group/banner/" + superGroup))).isTrue();
  }

  @Test
  void aSuperGroupDoesNotShowTheImagesOfAnother() throws IOException {
    uploads(
        given.group("styrit-25", given.superGroup("styrit", "board")),
        Picture.png(1),
        Picture.png(2));
    uploads(group, null, null);

    assertThat(get("/images/super-group/avatar/" + superGroup).body())
        .isEqualTo(get("/images/group/avatar/default").body());
    assertThat(get("/images/super-group/banner/" + superGroup).body())
        .isEqualTo(get("/images/group/banner/" + group).body());
  }

  @Test
  void theImageOfASuperGroupIsNeverCached() throws IOException {
    uploads(group, Picture.png(1), Picture.png(2));

    for (var image :
        new Page[] {
          get("/images/super-group/avatar/" + superGroup),
          get("/images/super-group/banner/" + superGroup)
        }) {
      assertThat(image.header("Content-Type")).isEqualTo("image/png");
      assertThat(image.header("Cache-Control")).isEqualTo("no-store");
      assertThat(image.header("ETag")).isNull();
    }
  }

  @Test
  void aSuperGroupThatDoesNotExistHasTheDefaultImages() {
    assertThat(get("/images/super-group/avatar/" + UUID.randomUUID()).body())
        .isEqualTo(get("/images/group/avatar/default").body());
  }

  @Test
  void aGroupThatDoesNotExistHasNoImage() {
    assertThat(get("/images/group/avatar/" + UUID.randomUUID()).status()).isEqualTo(500);
    assertThat(get("/images/group/banner/" + UUID.randomUUID()).status()).isEqualTo(500);
    assertThat(get("/images/group/avatar/digit").status()).isEqualTo(400);
  }

  @Test
  void anImageWhoseFileIsGoneIsAnError() {
    given.images(group, UUID.randomUUID() + "/file.png", null);

    assertThat(get("/images/group/avatar/" + group).status()).isEqualTo(500);
  }

  @Test
  void aFileOutsideTheUploadFolderIsNeverServed() throws IOException {
    var outside = Files.write(uploads.resolveSibling("outside.png"), Picture.png(1).bytes());
    try {
      given.images(group, "../outside.png", null);

      var answer = get("/images/group/avatar/" + group);

      assertThat(answer.status()).isEqualTo(500);
      assertThat(answer.header("Content-Type")).startsWith("text/html");
    } finally {
      Files.delete(outside);
    }
  }

  private Page get(String path) {
    return browser().get(path);
  }

  private void uploads(UUID group, Picture avatar, Picture banner) throws IOException {
    given.images(group, file(avatar), file(banner));
  }

  private String file(Picture picture) throws IOException {
    if (picture == null) return null;
    String uri = UUID.randomUUID() + "/file.png";
    Files.createDirectory(uploads.resolve(uri).getParent());
    Files.write(uploads.resolve(uri), picture.bytes());
    return uri;
  }
}
