package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetSignInSetupResponse;
import it.chalmers.gamma.rpc.v1.SignInSetupReason;
import it.chalmers.gamma.testing.PasskeyDevice;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SettingUpSignInTest extends SignInMethodsFixture {

  private static final String DONE =
      "You have already set up how you sign in. Continue to signing in.";
  private static final String KEY_FIRST = "Save a new recovery key first.";

  @Test
  void aNewAccountChoosesAPasskeyOrAPassword() {
    var shown = setUpNewAccount("alice").show();

    assertThat(shown).isEqualTo(open(SignInSetupReason.SIGN_IN_SETUP_REASON_NEW_ACCOUNT).build());
  }

  @Test
  void aMailedLinkLeadsToAPasskeyOrAPassword() {
    var shown = setUpWithEmail(given.member("alice")).show();

    assertThat(shown).isEqualTo(open(SignInSetupReason.SIGN_IN_SETUP_REASON_EMAIL).build());
  }

  @Test
  void aLinkFromAnAdminAsksForARecoveryKeyFirst() {
    var shown = setUpWithAdminLink(given.member("alice")).show();

    assertThat(shown)
        .isEqualTo(
            open(SignInSetupReason.SIGN_IN_SETUP_REASON_ADMIN_RECOVERY)
                .setNeedsRecoveryKey(true)
                .build());
  }

  @Test
  void aRecoveryKeyIsReplacedFirstOnlyWhenItIsTheOnlyWayBack() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var bruno = given.member("bruno");
    given.recoveryKey(bruno);
    givenEmailRecoveryOff(bruno);

    assertThat(setUpWithRecoveryKey(alice).show().getNeedsRecoveryKey()).isFalse();
    assertThat(setUpWithRecoveryKey(bruno).show().getNeedsRecoveryKey()).isTrue();
  }

  @Test
  void thePasswordMustBeLongEnoughAndTypedTwice() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);

    assertThat(refused(() -> setup.setPassword("short", "short")).fields())
        .isEqualTo(Map.of("newPassword", "The password must be at least 12 characters long."));
    assertThat(refused(() -> setup.setPassword(SetupPage.PASSWORD, "something else")).fields())
        .isEqualTo(Map.of("confirmPassword", "The passwords were not the same."));

    assertThat(stored(alice).password()).isNull();
    assertThat(setup.show().getDone()).isFalse();
  }

  @Test
  void theFirstPasswordFinishesTheSetup() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);

    setup.setPassword();

    assertThat(setup.show().getDone()).isTrue();
    assertThat(setup.show().getHasPassword()).isTrue();
    assertThat(notices(alice)).last().isEqualTo("A password was set for your account.");
    assertThat(setup.browser().isSignedIn()).isFalse();
    assertThat(browser().enterPassword(alice.cid(), SetupPage.PASSWORD).location())
        .doesNotContain("error");
  }

  @Test
  void aFinishedSetupAcceptsNothingMore() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.saveRecoveryKey();
    setup.setPassword();
    var before = stored(alice);
    int mails = notices(alice).size();

    assertDone(refused(() -> setup.setPassword("another new password", "another new password")));
    assertDone(refused(setup::startRecoveryKey));
    assertPasskeyRefused(setup);

    assertThat(stored(alice)).isEqualTo(before);
    assertThat(notices(alice)).hasSize(mails);
  }

  @Test
  void aFinishedSetupStaysFinishedWithoutItsRecoveryKey() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.saveRecoveryKey();
    setup.setPassword();
    db.update("DELETE FROM g_user_recovery_key");

    assertThat(setup.show().getDone()).isTrue();
    assertDone(refused(() -> setup.setPassword("another new password", "another new password")));
    assertDone(refused(setup::startRecoveryKey));
  }

  @Test
  void onePasskeyFinishesASetupOfAnyKind() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    given.recoveryKey(bruno);
    var carol = given.member("carol");
    var withLink = setUpWithAdminLink(carol);
    withLink.saveRecoveryKey();

    for (var setup :
        List.of(
            setUpNewAccount("david"),
            setUpWithEmail(alice),
            setUpWithRecoveryKey(bruno),
            withLink)) {
      String reason = setup.show().getReason().name();
      var passkey = new PasskeyDevice();
      assertThat(passkey.register(setup.browser(), "Phone").body())
          .as(reason)
          .contains("\"success\":true");

      assertThat(setup.show().getDone()).as(reason).isTrue();
      assertThat(setup.show().getHasPassword()).as(reason).isFalse();
      assertPasskeyRefused(setup);
      assertDone(refused(setup::setPassword));
      assertThat(passkey.signIn(browser()).status()).as(reason).isEqualTo(200);
    }
  }

  @Test
  void aRegistrationPreparedBeforeTheSetupWasFinishedIsRefused() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    String options = setup.browser().postJson("/webauthn/register/options", "").body();
    String prepared = new PasskeyDevice().registration(options, "Phone");
    setup.setPassword();

    var answer = setup.browser().postJson("/webauthn/register", prepared);

    assertThat(answer.location()).endsWith("/sign-in-setup");
    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(stored(alice).password()).isNotNull();
  }

  @Test
  void nothingIsChosenBeforeARequiredRecoveryKeyIsSaved() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);

    var refused = refused(setup::setPassword);

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(KEY_FIRST);
    assertPasskeyRefused(setup);
    assertThat(stored(alice).password()).isNull();
    assertThat(stored(alice).passkeys()).isEmpty();

    setup.saveRecoveryKey();
    assertThat(setup.show().getNeedsRecoveryKey()).isFalse();
    setup.setPassword();
    assertThat(stored(alice).password()).isNotNull();
  }

  @Test
  void anUnfinishedSetupCannotBeFinished() {
    var setup = setUpWithEmail(given.member("alice"));

    var refused = refused(setup::finish);

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo("Choose how you sign in first.");
    assertThat(setup.show().getDone()).isFalse();
  }

  @Test
  void finishingGoesToSigningIn() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    setup.setPassword();

    assertEnded(refused(setup::finish), "/login?sign-in-ready");

    assertThat(setup.browser().isSignedIn()).isFalse();
    assertThat(refused(setup::show).location()).startsWith("/login?");
  }

  @Test
  void aSetupLeadsEveryOtherPageBackToItself() {
    var browser = setUpWithAdminLink(given.member("alice")).browser();

    for (String page : List.of("/admin-recovery", "/", "/me/security", "/login/confirm")) {
      assertThat(browser.get(page).path()).isEqualTo("/sign-in-setup");
    }
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(browser.get("/sign-in-setup").status()).isEqualTo(200);
  }

  @Test
  void cancellingANewAccountSaysThatItNeedsAWayToSignIn() {
    var unfinished = setUpNewAccount("alice");
    var finished = setUpNewAccount("bruno");
    finished.setPassword();
    var other = setUpWithEmail(given.member("carol"));

    assertEnded(refused(unfinished::cancel), "/login?account-needs-sign-in");
    assertEnded(refused(finished::cancel), "/login?logout");
    assertEnded(refused(other::cancel), "/login?logout");

    assertThat(refused(unfinished::show).location()).startsWith("/login?");
  }

  @Test
  void theBrowserIsTrustedAfterARecoveryButNotAfterANewAccountOrAMailedLink() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    given.recoveryKey(bruno);
    var carol = given.member("carol");
    var withLink = setUpWithAdminLink(alice);
    withLink.saveRecoveryKey();

    for (var setup :
        List.of(
            withLink,
            setUpWithRecoveryKey(bruno),
            setUpWithEmail(carol),
            setUpNewAccount("david"))) {
      var shown = setup.show();
      setup.setPassword();
      refused(setup::finish);
      setup.browser().enterPassword(person(shown.getCid()).cid(), SetupPage.PASSWORD);
      setup.browser().get("/login/email");

      boolean recovered =
          List.of(
                  SignInSetupReason.SIGN_IN_SETUP_REASON_ADMIN_RECOVERY,
                  SignInSetupReason.SIGN_IN_SETUP_REASON_RECOVERY_KEY)
              .contains(shown.getReason());
      assertThat(setup.browser().isSignedIn()).as(shown.getReason().name()).isEqualTo(recovered);
    }
  }

  @Test
  void showingTheSetupTakesFewQueries() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var setup = setUpWithRecoveryKey(alice);
    setup.show();

    withinQueries(QUERIES, setup::show);
  }

  @Test
  void aMailedLinkCannotPutAPasskeyInPlaceOfAnApp() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    String token = given.passwordResetLink(alice);
    var before = stored(alice);

    var page = browser().post("/forgot-password/finalize/passkey", "token", token);

    assertThat(page.location()).isNull();
    assertThat(stored(alice)).isEqualTo(before);
    assertThat(isValidMailedLink(token)).isTrue();
  }

  /** Is the session allowed (asked by two filters), the progress, the key and the profile. */
  private static final int QUERIES = 5;

  private static GetSignInSetupResponse.Builder open(SignInSetupReason reason) {
    return GetSignInSetupResponse.newBuilder()
        .setCid("alice")
        .setNick("alice")
        .setReason(reason)
        .setCanAddPasskey(true);
  }

  private static void assertDone(Refused refused) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(DONE);
  }

  private static void assertPasskeyRefused(SetupPage setup) {
    assertThat(new PasskeyDevice().register(setup.browser(), "Phone").location())
        .endsWith("/sign-in-setup");
  }

  private static void assertEnded(Refused refused, String location) {
    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).isEqualTo(location);
    assertThat(refused.sessionEnded()).isTrue();
  }
}
