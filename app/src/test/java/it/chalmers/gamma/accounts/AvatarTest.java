package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AvatarTest extends GammaTest {

  private static final Map<String, String> REFUSED =
      Map.of("avatar", "Failed to upload avatar. Is it a JPG, GIF or PNG of at most 2MB?");

  private Person bob;
  private OwnAccount own;

  @BeforeEach
  void someoneIsSignedIn() {
    this.bob = given.member("bobby");
    this.own = new OwnAccount(signIn(bob));
  }

  @Test
  void anUploadedAvatarIsShownToEveryone() throws Exception {
    assertThat(own.show().getHasAvatar()).isFalse();

    var version = own.setAvatar(Pictures.png());

    assertThat(own.show().getHasAvatar()).isTrue();
    var shown = image(bob);
    assertThat(shown.statusCode()).isEqualTo(200);
    assertThat(shown.body()).isEqualTo(Pictures.png());
    assertThat(shown.headers().firstValue("Content-Type")).hasValue("image/png");
    assertThat(shown.headers().firstValue("ETag")).hasValue("\"" + version + "\"");
    var session = signIn(bob).session().getUser();
    assertThat(session.getAvatarVersion()).isEqualTo(version);
  }

  @Test
  void jpegAndGifAreShownAsWhatTheyAre() throws Exception {
    own.setAvatar(Pictures.jpeg());
    assertThat(image(bob).headers().firstValue("Content-Type")).hasValue("image/jpeg");

    own.setAvatar(Pictures.gif());
    assertThat(image(bob).headers().firstValue("Content-Type")).hasValue("image/gif");
  }

  @Test
  void anAvatarIsKeptByTheBrowserAsLongAsItsVersionIsAskedFor() {
    var version = own.setAvatar(Pictures.png());
    var browser = signIn(bob);
    var url = "/images/user/avatar/" + bob.id();

    assertThat(browser.get(url + "?v=" + version).header("Cache-Control"))
        .isEqualTo("max-age=31536000, public, immutable");
    assertThat(browser.get(url + "?v=older").header("Cache-Control")).isEqualTo("no-cache, public");
    assertThat(browser.get(url).header("Cache-Control")).isEqualTo("no-cache, public");
  }

  @Test
  void aVersionOfAnAvatarIsShownOnlyToThoseWhoAreSignedIn() {
    var version = own.setAvatar(Pictures.png());

    var answer = browser().get("/images/user/avatar/" + bob.id() + "?v=" + version);

    assertThat(answer.status()).isEqualTo(302);
    assertThat(answer.location()).isEqualTo("/login");
  }

  @Test
  void anUnchangedAvatarIsNotSentAgain() {
    var version = own.setAvatar(Pictures.png());

    var answer =
        browser()
            .send(
                browser()
                    .request("/images/user/avatar/" + bob.id())
                    .header("If-None-Match", "\"" + version + "\"")
                    .GET()
                    .build());

    assertThat(answer.status()).isEqualTo(304);
  }

  @Test
  void everyUploadIsANewVersionEvenOfTheSameImage() {
    var first = own.setAvatar(Pictures.png());

    var second = own.setAvatar(Pictures.png());

    assertThat(second).isNotEqualTo(first);
    assertThat(signIn(bob).session().getUser().getAvatarVersion()).isEqualTo(second);
  }

  @Test
  void ofTwoUploadsAtTheSameTimeEachIsToldItsOwnVersion() throws Exception {
    var onThePhone = new OwnAccount(signIn(bob));

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var first = inBackground(() -> own.setAvatar(Pictures.png()));
      var second = inBackground(() -> onThePhone.setAvatar(Pictures.gif()));
      lock.awaitWaiters(2).commit();

      assertThat(first.answer()).isNotEqualTo(second.answer());
      assertThat(signIn(bob).session().getUser().getAvatarVersion())
          .isIn(first.answer(), second.answer());
    }
    assertThat(db.queryForList("SELECT 1 FROM g_image_removal")).hasSize(1);
  }

  @Test
  void withoutAnAvatarTheDefaultIsShownWhoeverIsAskedFor() throws Exception {
    var nobody = new Person(UUID.randomUUID(), "nobody", "");

    var ofBob = image(bob);

    assertThat(ofBob.statusCode()).isEqualTo(200);
    assertThat(ofBob.headers().firstValue("ETag"))
        .hasValue("\"" + signIn(bob).session().getDefaultUserAvatarVersion() + "\"");
    assertThat(image(nobody).body()).isEqualTo(ofBob.body());
  }

  @Test
  void aRemovedAvatarGivesTheDefaultBack() throws Exception {
    own.setAvatar(Pictures.png());

    var version = own.removeAvatar();

    assertThat(version).isEqualTo(signIn(bob).session().getDefaultUserAvatarVersion());
    assertThat(own.show().getHasAvatar()).isFalse();
    assertThat(image(bob).headers().firstValue("ETag")).hasValue("\"" + version + "\"");
    assertThat(own.removeAvatar()).isEqualTo(version);
  }

  @Test
  void whatIsNotAnImageIsRefusedAndTheOldAvatarStays() {
    var version = own.setAvatar(Pictures.png());
    byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8);
    byte[] onlyTheStartOfAPng = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    for (byte[] file : new byte[][] {svg, onlyTheStartOfAPng, {}}) {
      var refused = refused(() -> own.setAvatar(file));

      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).isEqualTo(REFUSED);
    }
    assertThat(signIn(bob).session().getUser().getAvatarVersion()).isEqualTo(version);
  }

  @Test
  void anImageMayBeAsLargeAsThePageSays() {
    int limit = Math.toIntExact(signIn(bob).session().getImageUploadLimitBytes());

    own.setAvatar(Pictures.png(limit));
    var refused = refused(() -> own.setAvatar(Pictures.png(limit + 1)));

    assertThat(limit).isEqualTo(2 * 1024 * 1024);
    assertThat(refused.fields()).isEqualTo(REFUSED);
  }

  @Test
  void aReplacedAvatarIsDeletedFromTheDiskLater() {
    own.setAvatar(Pictures.png());
    var old = storedAvatar();

    own.setAvatar(Pictures.jpeg());

    assertThat(old).exists();
    jobs.removeQueuedImages();
    assertThat(old.getParent()).doesNotExist();
    assertThat(storedAvatar()).exists();
    assertThat(db.queryForList("SELECT 1 FROM g_image_removal")).isEmpty();
  }

  @Test
  void theAvatarsOfRemovedAvatarsAndDeletedAccountsAreDeletedFromTheDiskLater() {
    var carol = new OwnAccount(signIn(given.member("carol")));
    carol.setAvatar(Pictures.png());
    var ofCarol = storedAvatar();
    carol.removeAvatar();
    own.setAvatar(Pictures.png());
    var ofBob = storedAvatar();
    Users.of(signIn(given.admin("alice"))).delete(bob);

    jobs.removeQueuedImages();

    assertThat(ofCarol.getParent()).doesNotExist();
    assertThat(ofBob.getParent()).doesNotExist();
  }

  @Test
  void aQueuedImageThatIsInUseIsNotDeleted() {
    own.setAvatar(Pictures.png());
    db.update("INSERT INTO g_image_removal(image_uri) SELECT avatar_uri FROM g_user_avatar_uri");

    jobs.removeQueuedImages();

    assertThat(storedAvatar()).exists();
    assertThat(db.queryForList("SELECT 1 FROM g_image_removal")).isEmpty();
  }

  @Test
  void anImageThatCannotBeDeletedIsTriedAgainLater() throws Exception {
    own.setAvatar(Pictures.png());
    var old = storedAvatar();
    own.removeAvatar();
    Files.delete(old);
    var obstacle = Files.createFile(Files.createDirectory(old).resolve("obstacle"));

    jobs.removeQueuedImages();
    Files.delete(obstacle);
    jobs.removeQueuedImages();

    assertThat(old).exists();
    db.update("UPDATE g_image_removal SET retry_after=now()");
    jobs.removeQueuedImages();
    assertThat(old.getParent()).doesNotExist();
    assertThat(db.queryForList("SELECT 1 FROM g_image_removal")).isEmpty();
  }

  @Test
  void anUploadThatIsNotSavedLeavesTheOldAvatar() {
    var version = own.setAvatar(Pictures.png());

    try (var broken = new Broken(db, "UPDATE", "g_user_avatar_uri")) {
      assertThat(refused(() -> own.setAvatar(Pictures.gif())).code()).isEqualTo("internal");
    }

    assertThat(signIn(bob).session().getUser().getAvatarVersion()).isEqualTo(version);
    assertThat(db.queryForList("SELECT 1 FROM g_image_removal")).isEmpty();
  }

  private Path storedAvatar() {
    return uploads.resolve(
        db.queryForObject("SELECT avatar_uri FROM g_user_avatar_uri", String.class));
  }

  /** {@code Page} has no bytes, only text. */
  private HttpResponse<byte[]> image(Person person) throws IOException, InterruptedException {
    try (var client = HttpClient.newHttpClient()) {
      return client.send(
          browser().request("/images/user/avatar/" + person.id()).GET().build(),
          HttpResponse.BodyHandlers.ofByteArray());
    }
  }
}
