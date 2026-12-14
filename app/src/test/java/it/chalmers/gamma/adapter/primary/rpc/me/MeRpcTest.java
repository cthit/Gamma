package it.chalmers.gamma.adapter.primary.rpc.me;

import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.clear;
import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.fails;
import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.fieldMessage;
import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.invalidFields;
import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.signInAndCall;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.image.ImageFacade;
import it.chalmers.gamma.app.image.domain.Image;
import it.chalmers.gamma.app.user.MeFacade;
import it.chalmers.gamma.app.user.PersonalProfile;
import it.chalmers.gamma.app.user.UserPasswords;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.emailchange.UserEmailChangeFacade;
import it.chalmers.gamma.rpc.v1.ChangePasswordRequest;
import it.chalmers.gamma.rpc.v1.ConfirmEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.LoadedProfile;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.SetAvatarRequest;
import it.chalmers.gamma.rpc.v1.UpdateMeRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class MeRpcTest {

  private final GammaUser user = MeRpcTestSupport.user();
  private final MeRpcTestSupport.RecordingSignIn signIn = new MeRpcTestSupport.RecordingSignIn();
  private final List<String> calls = new ArrayList<>();

  @BeforeEach
  void signIn() {
    signInAndCall(this.user);
  }

  @AfterEach
  void signOut() {
    clear();
  }

  @Test
  void invalidProfileChangesAreNotSaved() {
    MeRpc rpc = rpc(meFacade());

    assertEquals(
        List.of("nick", "language"),
        invalidFields(() ->
            rpc.updateMe(
                UpdateMeRequest.newBuilder()
                    .setNick("")
                    .setFirstName("Jim")
                    .setLastName("Halpert")
                    .setLanguage("DE")
                    .build())));
    assertEquals(List.of(), this.calls);

    rpc.updateMe(
        UpdateMeRequest.newBuilder()
            .setNick("Big Tuna")
            .setFirstName("Jim")
            .setLastName("Halpert")
            .setLanguage("SV")
            .build());
    rpc.updateMe(
        UpdateMeRequest.newBuilder()
            .setNick("Tuna")
            .setFirstName("Jim")
            .setLastName("Halpert")
            .setLanguage("EN")
            .setLoaded(
                LoadedProfile.newBuilder()
                    .setNick("Big Tuna")
                    .setFirstName("Jim")
                    .setLastName("Halpert")
                    .setLanguage("SV"))
            .build());
    assertEquals(List.of("updateMe Big Tuna SV", "updateMe Tuna EN from Big Tuna SV"), this.calls);
  }

  @Test
  void onlyImagesWithinTheLimitAreSavedAsAvatar() {
    MeRpc rpc = rpc(meFacade());

    assertEquals(
        List.of("avatar"),
        invalidFields(() ->
            rpc.setAvatar(
                SetAvatarRequest.newBuilder()
                    .setImage(ByteString.copyFromUtf8("<svg onload=alert(1)>"))
                    .build())));
    byte[] tooLarge = new byte[2 * 1024 + 1];
    tooLarge[0] = (byte) 0x89;
    System.arraycopy(new byte[] {'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, 0, tooLarge, 1, 7);
    assertEquals(
        List.of("avatar"),
        invalidFields(() ->
            rpc.setAvatar(
                SetAvatarRequest.newBuilder().setImage(ByteString.copyFrom(tooLarge)).build())));
    assertEquals(List.of(), this.calls);

    byte[] png = new byte[16];
    System.arraycopy(tooLarge, 0, png, 0, 8);
    assertEquals(
        "saved",
        rpc.setAvatar(SetAvatarRequest.newBuilder().setImage(ByteString.copyFrom(png)).build())
            .getAvatarVersion());
    assertEquals(List.of("setAvatar"), this.calls);
  }

  @Test
  void aWrongCurrentPasswordKeepsTheSession() {
    UserPasswords passwords =
        new UserPasswords(null, null, null, null, null) {
          @Override
          public void updatePassword(UpdatePassword updatePassword)
              throws PasswordIncorrectException {
            throw new PasswordIncorrectException();
          }
        };
    MeRpc rpc = rpc(meFacade(), null, passwords);

    assertEquals(
        "Passwords not correct",
        fieldMessage(() ->
            rpc.changePassword(
                ChangePasswordRequest.newBuilder()
                    .setCurrentPassword("wrong-password")
                    .setNewPassword("new-password-1337")
                    .setConfirmNewPassword("new-password-1337")
                    .build())));
    assertEquals(0, this.signIn.ended);
  }

  @Test
  void changingThePasswordEndsTheSession() {
    List<UserPasswords.UpdatePassword> changes = new ArrayList<>();
    UserPasswords passwords =
        new UserPasswords(null, null, null, null, null) {
          @Override
          public void updatePassword(UpdatePassword updatePassword) {
            changes.add(updatePassword);
          }
        };
    MeRpc rpc = rpc(meFacade(), null, passwords);

    assertEquals(
        List.of("newPassword", "confirmNewPassword"),
        invalidFields(() ->
            rpc.changePassword(
                ChangePasswordRequest.newBuilder()
                    .setCurrentPassword("password1337")
                    .setNewPassword("short")
                    .setConfirmNewPassword("short")
                    .build())));
    assertEquals(List.of(), changes);

    rpc.changePassword(
        ChangePasswordRequest.newBuilder()
            .setCurrentPassword("password1337")
            .setNewPassword("new-password-1337")
            .setConfirmNewPassword("new-password-1337")
            .build());
    assertEquals(
        List.of(
            new UserPasswords.UpdatePassword(
                "password1337", "new-password-1337", "new-password-1337")),
        changes);
    assertEquals(1, this.signIn.ended);
  }

  @Test
  void emailChangeErrorsAreShownAtTheirFields() {
    UserEmailChangeFacade emails =
        new UserEmailChangeFacade(
            new AccessGuard(new AuthenticationExtractor(), null),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            org.springframework.transaction.support.TransactionOperations.withoutTransaction(),
            () -> true,
            "http://localhost") {
          @Override
          public void requestEmailChange(String newEmailString, String currentPassword)
              throws PasswordIncorrectException, EmailAlreadyInUseException {
            if (currentPassword.isEmpty()) {
              throw new PasswordIncorrectException();
            }
            throw new EmailAlreadyInUseException();
          }

          @Override
          public String confirmEmailChange(String token) throws InvalidTokenException {
            throw new InvalidTokenException();
          }
        };
    MeRpc rpc = rpc(meFacade(), emails, null);

    assertEquals(
        List.of("newEmail"),
        invalidFields(() ->
            rpc.requestEmailChange(
                RequestEmailChangeRequest.newBuilder().setNewEmail("not an email").build())));
    assertEquals(
        "Password is not correct",
        fieldMessage(() ->
            rpc.requestEmailChange(
                RequestEmailChangeRequest.newBuilder().setNewEmail("new@example.org").build())));
    assertEquals(
        "Another account already uses this email",
        fieldMessage(() ->
            rpc.requestEmailChange(
                RequestEmailChangeRequest.newBuilder()
                    .setNewEmail("new@example.org")
                    .setCurrentPassword("password1337")
                    .build())));
    fails(
        RpcCode.FAILED_PRECONDITION,
        () -> rpc.confirmEmailChange(ConfirmEmailChangeRequest.newBuilder().setToken("t").build()));
  }

  private MeFacade meFacade() {
    return new StubMeFacade();
  }

  private MeRpc rpc(MeFacade me) {
    return rpc(me, null, null);
  }

  private MeRpc rpc(MeFacade me, UserEmailChangeFacade emails, UserPasswords passwords) {
    ImageFacade images =
        new ImageFacade(
            new AccessGuard(new AuthenticationExtractor(), null), null, null, null, null) {
          @Override
          public String getAvatarVersion(UUID userId) {
            return "read again";
          }
        };
    return new MeRpc(me, passwords, emails, null, images, this.signIn, DataSize.ofKilobytes(2));
  }

  private class StubMeFacade extends MeFacade {

    StubMeFacade() {
      super(new AccessGuard(new AuthenticationExtractor(), null), null, null, null, null);
    }

    @Override
    public PersonalProfile getMe() {
      return fail("Not needed");
    }

    @Override
    public void updateMe(Profile profile, Optional<Profile> loaded) {
      calls.add(
          "updateMe "
              + profile.nick()
              + " "
              + profile.language()
              + loaded.map(shown -> " from " + shown.nick() + " " + shown.language()).orElse(""));
    }

    @Override
    public String setAvatar(Image image) {
      calls.add("setAvatar");
      return "saved";
    }
  }
}
