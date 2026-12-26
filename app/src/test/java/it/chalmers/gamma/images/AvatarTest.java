package it.chalmers.gamma.images;

import static it.chalmers.gamma.images.Pictures.picture;
import static it.chalmers.gamma.images.Pictures.png;
import static it.chalmers.gamma.images.Pictures.pngOfSize;
import static it.chalmers.gamma.images.Pictures.shows;
import static it.chalmers.gamma.images.Pictures.uploaded;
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
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AvatarTest extends GammaTest {

  private Person alice;
  private Browser browser;

  @BeforeEach
  void aMember() throws IOException {
    Pictures.deleteUploaded(uploads);
    alice = given.member("alice");
    browser = signIn(alice);
  }

  @ParameterizedTest
  @CsvSource({"png, png, image/png", "jpg, jpg, image/jpeg", "gif, gif, image/gif"})
  void anAvatarIsKeptAsItWasUploadedAndShownToAnyone(String format, String file, String type) {
    byte[] picture = picture(format, 0xCC0000);

    String version = upload(picture);

    var shown = avatarOf(alice.uuid());
    assertThat(shows(shown, picture)).isTrue();
    assertThat(shown.header("Content-Type")).isEqualTo(type);
    assertThat(shown.header("ETag")).isEqualTo("\"" + version + "\"");
    assertThat(browser.session().getUser().getAvatarVersion()).isEqualTo(version);
    assertThat(hasAvatar()).isTrue();
    assertThat(uploaded(uploads)).singleElement().asString().matches(".{36}/file\\." + file);
    assertThat(avatarUri()).isEqualTo(uploaded(uploads));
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
    byte[] picture = png(1);
    upload(picture);
    db.update("UPDATE g_user SET locked=true");

    assertThat(shows(avatarOf(alice.uuid()), picture)).isTrue();
  }

  @Test
  void aNewAvatarReplacesTheOldOne() {
    String first = upload(png(1));
    String firstFile = avatarUri().getFirst();

    String second = upload(png(2));

    assertThat(second).isNotEqualTo(first);
    assertThat(shows(avatarOf(alice.uuid()), png(2))).isTrue();
    assertThat(imagesToRemove()).containsExactly(firstFile);
    assertThat(avatarUri()).hasSize(1).doesNotContain(firstFile);
  }

  @Test
  void aRemovedAvatarGivesTheDefaultBack() {
    upload(png(1));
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
    assertThat(browser.session().getImageUploadLimitBytes()).isEqualTo(Pictures.TWO_MEBIBYTES);
    assertThat(browser.session().getImageUploadLimitText()).isEqualTo("2MB");

    String version = upload(pngOfSize(Pictures.TWO_MEBIBYTES));

    assertRefused(pngOfSize(Pictures.TWO_MEBIBYTES + 1));
    assertThat(browser.session().getUser().getAvatarVersion()).isEqualTo(version);
  }

  @Test
  void onlyPicturesAreSaved() {
    assertRefused("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes());
    assertRefused(new byte[0]);

    assertThat(uploaded(uploads)).isEmpty();
    assertThat(hasAvatar()).isFalse();
  }

  @Test
  void aFileThatOnlyStartsLikeAPictureIsNotSaved() {
    byte[] broken = java.util.Arrays.copyOf(png(1), 20);

    assertRefused(broken);

    assertThat(uploaded(uploads)).isEmpty();
  }

  @Test
  void anAccountDeletedDuringTheUploadLeavesNoFile() throws Exception {
    browser.csrf();
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var call = inBackground(() -> upload(png(1)));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_user WHERE user_id=?", alice.uuid());
      lock.commit();

      assertThat(refused(call::answer).code()).isEqualTo("not_found");
    }
    assertThat(uploaded(uploads)).isEmpty();
  }

  private void assertRefused(byte[] file) {
    var refused = refused(() -> upload(file));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsOnlyKeys("avatar")
        .containsValue("Failed to upload avatar. Is it a JPG, GIF or PNG of at most 2MB?");
  }

  private String upload(byte[] picture) {
    return browser
        .rpc(MeServiceRpc.class)
        .setAvatar(SetAvatarRequest.newBuilder().setImage(ByteString.copyFrom(picture)).build())
        .getAvatarVersion();
  }

  private boolean hasAvatar() {
    return browser.rpc(MeServiceRpc.class).getMe(GetMeRequest.getDefaultInstance()).getHasAvatar();
  }

  private Page avatarOf(UUID user) {
    return browser().get("/images/user/avatar/" + user);
  }

  private List<String> avatarUri() {
    return db.queryForList("SELECT avatar_uri FROM g_user_avatar_uri", String.class);
  }

  private List<String> imagesToRemove() {
    return db.queryForList("SELECT image_uri FROM g_image_removal", String.class);
  }
}
