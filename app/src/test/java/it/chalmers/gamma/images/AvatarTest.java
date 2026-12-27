package it.chalmers.gamma.images;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.RemoveAvatarRequest;
import it.chalmers.gamma.rpc.v1.SetAvatarRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Picture;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AvatarTest extends GammaTest {

  private static final int LIMIT = 2 * 1024 * 1024;

  private Person alice;
  private Browser browser;

  @BeforeEach
  void aMember() {
    alice = given.member("alice");
    browser = signIn(alice);
  }

  @ParameterizedTest
  @CsvSource({"png, image/png", "jpg, image/jpeg", "gif, image/gif"})
  void anAvatarIsKeptAsItWasUploadedAndShownToAnyone(String format, String type) {
    var picture =
        switch (format) {
          case "png" -> Picture.png(1);
          case "jpg" -> Picture.jpg(1);
          default -> Picture.gif(1);
        };

    String version = upload(picture);

    var shown = avatarOf(alice.uuid());
    assertThat(picture.isShownBy(shown)).isTrue();
    assertThat(shown.header("Content-Type")).isEqualTo(type);
    assertThat(shown.header("ETag")).isEqualTo("\"" + version + "\"");
    assertThat(this.browser.get(address(alice.uuid()) + "?v=" + version).header("Cache-Control"))
        .isEqualTo("max-age=31536000, public, immutable");
    assertThat(browser.session().getUser().getAvatarVersion()).isEqualTo(version);
    assertThat(hasAvatar()).isTrue();
    assertThat(Uploads.in(uploads)).singleElement().asString().matches(".{36}/file\\." + format);
    assertThat(avatarUri()).isEqualTo(Uploads.in(uploads));
  }

  @Test
  void someoneWithoutAnAvatarHasTheDefaultOne() {
    var session = browser.session();

    var shown = avatarOf(alice.uuid());

    assertThat(shown.status()).isEqualTo(200);
    assertThat(shown.header("Content-Type")).isEqualTo("image/jpeg");
    assertThat(shown.header("ETag")).isEqualTo("\"" + session.getDefaultUserAvatarVersion() + "\"");
    assertThat(session.getUser().getAvatarVersion())
        .isEqualTo(session.getDefaultUserAvatarVersion());
    assertThat(hasAvatar()).isFalse();
  }

  @Test
  void nobodyCanTellFromTheImageThatAnAccountDoesNotExist() {
    var unknown = avatarOf(UUID.randomUUID());

    assertThat(unknown.status()).isEqualTo(200);
    assertThat(unknown.body()).isEqualTo(avatarOf(alice.uuid()).body());
  }

  @Test
  void theAvatarOfALockedAccountIsStillShown() {
    var picture = Picture.png(1);
    upload(picture);
    db.update("UPDATE g_user SET locked=true");

    assertThat(picture.isShownBy(avatarOf(alice.uuid()))).isTrue();
  }

  @Test
  void aNewAvatarReplacesTheOldOne() {
    String first = upload(Picture.png(1));
    String firstFile = avatarUri().getFirst();

    String second = upload(Picture.png(2));

    assertThat(second).isNotEqualTo(first);
    assertThat(Picture.png(2).isShownBy(avatarOf(alice.uuid()))).isTrue();
    assertThat(imagesToRemove()).containsExactly(firstFile);
    assertThat(avatarUri()).hasSize(1).doesNotContain(firstFile);
    assertThat(uploads.resolve(firstFile)).exists();
    jobs.removeQueuedImages();
    assertThat(Uploads.in(uploads)).isEqualTo(avatarUri());
  }

  @Test
  void onlyTheLatestAvatarIsShownButEveryStoredFileIsKeptUntilRemoval() {
    upload(Picture.png(1));
    String older = avatarUri().getFirst();
    String version = upload(Picture.png(2));
    String current = avatarUri().getFirst();
    db.update(
        """
        INSERT INTO g_user_avatar_uri(user_id,avatar_uri,created_at,updated_at,version)
        VALUES(?,?,now()-interval '1 day',now()-interval '1 day',1)
        """,
        alice.uuid(),
        older);

    var shown = avatarOf(alice.uuid());

    assertThat(Picture.png(2).isShownBy(shown)).isTrue();
    assertThat(shown.header("ETag")).isEqualTo("\"" + version + "\"");
    assertThat(browser.session().getUser().getAvatarVersion()).isEqualTo(version);
    assertThat(hasAvatar()).isTrue();
    jobs.removeQueuedImages();
    assertThat(Uploads.in(uploads)).containsExactlyInAnyOrder(older, current);
    assertThat(imagesToRemove()).isEmpty();

    browser.rpc(MeServiceRpc.class).removeAvatar(RemoveAvatarRequest.getDefaultInstance());

    assertThat(hasAvatar()).isFalse();
    assertThat(avatarUri()).isEmpty();
    assertThat(imagesToRemove()).containsExactlyInAnyOrder(older, current);
    jobs.removeQueuedImages();
    assertThat(Uploads.in(uploads)).isEmpty();
  }

  @Test
  void theAvatarsOfOthersStay() {
    var bruno = given.member("bruno");
    given.avatar(bruno, "bruno.png");
    upload(Picture.png(1));
    upload(Picture.png(2));

    browser.rpc(MeServiceRpc.class).removeAvatar(RemoveAvatarRequest.getDefaultInstance());

    assertThat(count("g_user_avatar_uri WHERE user_id=? AND avatar_uri='bruno.png'", bruno.uuid()))
        .isOne();
  }

  @Test
  void everyUploadIsANewVersionEvenOfTheSameImage() {
    String first = upload(Picture.png(1));

    String second = upload(Picture.png(1));

    assertThat(second).isNotEqualTo(first);
    assertThat(browser.session().getUser().getAvatarVersion()).isEqualTo(second);
  }

  @Test
  void ofTwoUploadsAtTheSameTimeEachIsToldItsOwnVersion() {
    var calls = hold(alice).inOrder(() -> upload(Picture.png(1)), () -> upload(Picture.png(2)));

    String last = calls.getLast().answer();
    assertThat(calls.getFirst().answer()).isNotEqualTo(last);
    assertThat(browser.session().getUser().getAvatarVersion()).isEqualTo(last);
    assertThat(Picture.png(2).isShownBy(avatarOf(alice.uuid()))).isTrue();
    assertThat(imagesToRemove()).hasSize(1);
  }

  @Test
  void anUploadThatCannotBeSavedLeavesTheOldAvatar() {
    String version = upload(Picture.png(1));

    try (var _ = failing("UPDATE ON g_user_avatar_uri")) {
      assertThat(refused(() -> upload(Picture.png(2))).code()).isEqualTo("internal");
    }

    assertThat(browser.session().getUser().getAvatarVersion()).isEqualTo(version);
    assertThat(imagesToRemove()).isEmpty();
  }

  @Test
  void aRemovedAvatarGivesTheDefaultBack() {
    upload(Picture.png(1));
    var file = avatarUri();

    var answer =
        browser.rpc(MeServiceRpc.class).removeAvatar(RemoveAvatarRequest.getDefaultInstance());

    assertThat(answer.getAvatarVersion())
        .isEqualTo(browser.session().getDefaultUserAvatarVersion());
    assertThat(avatarOf(alice.uuid()).body()).isEqualTo(avatarOf(UUID.randomUUID()).body());
    assertThat(hasAvatar()).isFalse();
    assertThat(imagesToRemove()).isEqualTo(file);
  }

  @Test
  void removingAnAvatarThatIsNotThereChangesNothing() {
    var answer =
        browser.rpc(MeServiceRpc.class).removeAvatar(RemoveAvatarRequest.getDefaultInstance());

    assertThat(answer.getAvatarVersion())
        .isEqualTo(browser.session().getDefaultUserAvatarVersion());
    assertThat(imagesToRemove()).isEmpty();
  }

  @Test
  void twoMebibytesIsTheMost() {
    assertThat(browser.session().getImageUploadLimitBytes()).isEqualTo(LIMIT);
    assertThat(browser.session().getImageUploadLimitText()).isEqualTo("2MB");

    String version = upload(Picture.png(1).paddedTo(LIMIT));

    assertRefused(Picture.png(1).paddedTo(LIMIT + 1));
    assertThat(browser.session().getUser().getAvatarVersion()).isEqualTo(version);
  }

  @Test
  void onlyPicturesAreSaved() {
    assertRefused(new Picture("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes()));
    assertRefused(new Picture(new byte[0]));

    assertThat(Uploads.in(uploads)).isEmpty();
    assertThat(hasAvatar()).isFalse();
  }

  @Test
  void aFileThatOnlyStartsLikeAPictureIsNotSaved() {
    assertRefused(Picture.png(1).paddedTo(20));

    assertThat(Uploads.in(uploads)).isEmpty();
  }

  @Test
  void anAccountDeletedDuringTheUploadLeavesNoFile() {
    browser.csrf();
    var refused =
        refused(() ->
            hold(alice)
                .during(
                    () -> upload(Picture.png(1)),
                    other -> other.update("DELETE FROM g_user WHERE user_id=?", alice.uuid())));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(Uploads.in(uploads)).isEmpty();
  }

  private void assertRefused(Picture file) {
    var refused = refused(() -> upload(file));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsOnlyKeys("avatar")
        .containsValue("Failed to upload avatar. Is it a JPG, GIF or PNG of at most 2MB?");
  }

  private String upload(Picture picture) {
    return browser
        .rpc(MeServiceRpc.class)
        .setAvatar(
            SetAvatarRequest.newBuilder().setImage(ByteString.copyFrom(picture.bytes())).build())
        .getAvatarVersion();
  }

  private boolean hasAvatar() {
    return browser.rpc(MeServiceRpc.class).getMe(GetMeRequest.getDefaultInstance()).getHasAvatar();
  }

  private Page avatarOf(UUID user) {
    return browser().get(address(user));
  }

  private static String address(UUID user) {
    return "/images/user/avatar/" + user;
  }

  private List<String> avatarUri() {
    return db.queryForList("SELECT avatar_uri FROM g_user_avatar_uri", String.class);
  }

  private List<String> imagesToRemove() {
    return db.queryForList("SELECT image_uri FROM g_image_removal", String.class);
  }
}
