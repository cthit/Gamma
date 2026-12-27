package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminRecoveryServiceRpc;
import it.chalmers.gamma.rpc.v1.FinishSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.SignInSetupReason;
import it.chalmers.gamma.rpc.v1.SignInSetupServiceRpc;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.PasskeyDevice;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ResetPasswordTest extends RegistrationSteps {

  private static final String DEAD_LINK = "Token has expired, please restart the reset flow.";

  @Test
  void aNewPasswordReplacesTheOldPasswordThePasskeysAndAllSessions() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    var elsewhere = signIn(alice);
    clientAccess(alice);
    String token = given.passwordResetLink(alice);
    var browser = browser();

    finish(browser, newPassword(token));

    assertThat(passwordWorks("alice", PASSWORD)).isTrue();
    assertThat(passwordWorks("alice", Given.PASSWORD)).isFalse();
    assertThat(phone.signIn(browser()).status()).isEqualTo(401);
    assertThat(count("user_credentials")).isZero();
    assertThat(elsewhere.session().hasUser()).isFalse();
    assertThat(browser.session().hasUser()).isFalse();
    assertThat(clientsHaveAccess(alice)).isFalse();
  }

  @Test
  void theOwnerIsToldThatThePasswordWasReset() {
    var alice = given.member("alice");

    finish(browser(), newPassword(given.passwordResetLink(alice)));

    var mail = lastMailTo(alice.email());
    assertThat(mail.subject())
        .isEqualTo("Your sign-in security at the IT division of Chalmers changed");
    assertThat(mail.body())
        .isEqualTo(
            """
            The sign-in security of account alice changed.

            Your password was reset through email. Old passkeys and sessions were revoked. An existing authenticator app is still required.

            If you did not do this, contact ita@chalmers.it immediately.\
            """);
  }

  @Test
  void aLinkWorksOnce() {
    String token = given.passwordResetLink(given.member("alice"));
    finish(browser(), newPassword(token));

    var refused =
        refused(() ->
            finish(
                browser(),
                newPassword(token)
                    .setPassword("another-password-1")
                    .setConfirmPassword("another-password-1")));

    assertThatTheLinkIsDead(token);
    assertThat(refused.text()).isEqualTo(DEAD_LINK);
    assertThat(passwordWorks("alice", PASSWORD)).isTrue();
  }

  @Test
  void aBadPasswordKeepsTheLinkAndTheOldPassword() {
    String token = given.passwordResetLink(given.member("alice"));

    var differs =
        refused(() -> finish(browser(), newPassword(token).setConfirmPassword("different-one")));
    var tooShort =
        refused(() ->
            finish(browser(), newPassword(token).setPassword("short").setConfirmPassword("short")));

    assertThat(differs.code()).isEqualTo("failed_precondition");
    assertThat(differs.text()).isEqualTo("Please properly confirm password");
    assertThat(tooShort.code()).isEqualTo("failed_precondition");
    assertThat(tooShort.text()).isEqualTo("Must be at least 12");
    assertThat(passwordWorks("alice", Given.PASSWORD)).isTrue();
    assertThat(resetWorks(token)).isTrue();
  }

  @Test
  void anUnknownOrExpiredLinkChangesNothing() {
    String token = given.passwordResetLink(given.member("alice"));
    db.update("UPDATE g_password_reset SET created_at=now()-interval '16 minutes'");

    for (String dead : List.of(token, "unknown", "")) assertThatTheLinkIsDead(dead);
    assertThat(passwordWorks("alice", Given.PASSWORD)).isTrue();
  }

  @Test
  void theRecoveryLinkFromAnAdministratorSetsNoPassword() {
    String token = given.adminRecoveryLink(given.member("alice"));

    assertThatTheLinkIsDead(token);

    assertThat(count("g_password_reset")).isEqualTo(1);
    assertThat(passwordWorks("alice", Given.PASSWORD)).isTrue();
  }

  @Test
  void onlyTheLinkOfAnAdministratorStartsARecovery() {
    String fromAdmin = given.adminRecoveryLink(given.member("alice"));
    String emailed = given.passwordResetLink(given.member("bruno"));

    assertThat(startsRecovery(fromAdmin)).isTrue();
    assertThat(Stream.of(emailed, "unknown", "").map(this::startsRecovery)).containsOnly(false);
  }

  @Test
  void aLinkIsDeadWhileTheAccountMayNotBeRecoveredByEmail() {
    var alice = given.member("alice");
    String token = given.passwordResetLink(alice);

    given.adminRights(alice);
    assertThatTheLinkIsDead(token);
    db.update("DELETE FROM g_admin_user");
    db.update("UPDATE g_user SET email_recovery=false");
    assertThatTheLinkIsDead(token);
    db.update("UPDATE g_user SET email_recovery=true, locked=true");
    assertThatTheLinkIsDead(token);

    db.update("UPDATE g_user SET locked=false");
    assertThat(resetWorks(token)).isTrue();
  }

  @Test
  void aRememberedBrowserIsNotAskedForACodeByEmail() {
    var alice = given.member("alice");
    var remembered = browser();
    finish(remembered, newPassword(given.passwordResetLink(alice)).setRemember(true));

    remembered.enterPassword("alice", PASSWORD);
    remembered.get("/login/email");
    var other = browser();
    assertThat(other.enterPassword("alice", PASSWORD).path()).isEqualTo("/");
    other.get("/login/email");

    assertThat(remembered.session().getUser().getCid()).isEqualTo("alice");
    assertThat(other.session().hasUser()).isFalse();
    assertThat(other.cookie("gamma-trusted-browser")).isNull();
  }

  @Test
  void theLimitsOfGuessingCodesStartOver() {
    var alice = given.member("alice");
    String token = given.passwordResetLink(alice);
    for (String limit : List.of("totp:", "sign-in-email-code:", "sign-in-email-mail:")) {
      redis.opsForValue().set("throttle:" + limit + alice.id(), "11");
    }
    redis.opsForValue().set("throttle:" + alice.id() + "-password-reset", "3");

    finish(browser(), newPassword(token));

    assertThat(redis.keys("throttle:*"))
        .containsExactly("throttle:" + alice.id() + "-password-reset");
  }

  @Test
  void anAuthenticatorAppIsStillAskedForAndAPasskeyCannotReplaceIt() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    String token = given.passwordResetLink(alice);
    assertThat(openReset(token, browser()).getCanSetUpPasskey()).isFalse();

    assertThat(setUpPasskey(browser(), token).location()).isNull();
    assertThat(resetWorks(token)).isTrue();
    assertThat(passwordWorks("alice", Given.PASSWORD)).isTrue();

    var browser = browser();
    finish(browser, newPassword(token).setRemember(true));
    browser.enterPassword("alice", PASSWORD);
    assertThat(browser.get("/me").location()).endsWith("/login/totp");
    assertThat(count("g_user_totp")).isEqualTo(1);
  }

  @Test
  void addingAnAuthenticatorWhileRecoveryWaitsForTheAccountRulesOutPasskeySetup() {
    var alice = given.member("alice");
    String token = given.passwordResetLink(alice);
    var browser = browser();
    assertThat(openReset(token, browser).getCanSetUpPasskey()).isTrue();

    var answer =
        hold(alice)
            .during(
                () -> setUpPasskey(browser, token),
                other -> new Given(other).authenticatorApp(alice));

    assertThat(answer.location()).isNull();
    var options = openReset(token, browser);
    assertThat(options.getValid()).isTrue();
    assertThat(options.getCanSetUpPasskey()).isFalse();
    assertThat(count("g_user_totp")).isOne();
    assertThat(passwordWorks("alice", Given.PASSWORD)).isTrue();
  }

  @Test
  void aLinkSetsUpAPasskeyInsteadOfThePasswordAndOldPasskeys() {
    var alice = given.member("alice");
    var old = given.passkey(alice);
    var elsewhere = signIn(alice);
    clientAccess(alice);
    String token = given.passwordResetLink(alice);
    var browser = browser();
    browser.csrf();
    String session = browser.sessionId();

    var answer = setUpPasskey(browser, token);

    assertThat(answer.status()).isEqualTo(302);
    assertThat(answer.location()).isEqualTo("/sign-in-setup");
    assertThat(browser.sessionId()).isNotEqualTo(session);
    assertThat(passwordWorks("alice", Given.PASSWORD)).isFalse();
    assertThat(old.signIn(browser()).status()).isEqualTo(401);
    assertThat(elsewhere.session().hasUser()).isFalse();
    assertThat(clientsHaveAccess(alice)).isFalse();
    assertThatTheLinkIsDead(token);
    assertThat(lastMailTo(alice.email()).body())
        .contains(
            "\n\nEmail recovery was used to set up a new sign-in method. Your old credentials and sessions were revoked.\n\n");

    var setup = browser.rpc(SignInSetupServiceRpc.class);
    var state = setup.getSignInSetup(GetSignInSetupRequest.getDefaultInstance());
    assertThat(state.getReason()).isEqualTo(SignInSetupReason.SIGN_IN_SETUP_REASON_EMAIL);
    assertThat(state.getHasPassword()).isFalse();
    assertThat(state.getCanAddPasskey()).isTrue();
    assertThat(state.getNeedsRecoveryKey()).isFalse();
    var phone = new PasskeyDevice();
    phone.register(browser, "New phone");
    var ended =
        refused(() -> setup.finishSignInSetup(FinishSignInSetupRequest.getDefaultInstance()));
    assertThat(ended.location()).isEqualTo("/login?sign-in-ready");
    var signedIn = browser();
    phone.signIn(signedIn);
    assertThat(signedIn.session().getUser().getCid()).isEqualTo("alice");
  }

  @Test
  void aDeadLinkSetsUpNoPasskey() {
    var alice = given.member("alice");
    given.passwordResetLink(alice);
    var browser = browser();

    for (String dead : List.of("unknown", "", given.adminRecoveryLink(given.member("bruno")))) {
      assertThat(setUpPasskey(browser, dead).location()).isNull();
    }

    assertThat(browser.session().hasUser()).isFalse();
    assertThat(count("g_user WHERE password IS NULL")).isZero();
    assertThat(count("g_password_reset")).isEqualTo(2);
  }

  @Test
  void someoneWhoIsSignedInSetsUpNoPasskeyAndKeepsTheLink() {
    var alice = given.member("alice");
    String token = given.passwordResetLink(alice);
    var browser = signIn(alice);

    assertThat(setUpPasskey(browser, token).location()).endsWith("/");

    assertThat(browser.isSignedIn()).isTrue();
    assertThat(resetWorks(token)).isTrue();
  }

  @Test
  void aLinkSentTwiceIsUsedOnce() {
    var alice = given.member("alice");
    String token = given.passwordResetLink(alice);

    var calls =
        hold(alice)
            .inOrder(
                () -> finished(token), () -> setUpPasskey(browser(), token).location() != null);

    assertThat(calls).extracting(Background::answer).containsExactlyInAnyOrder(true, false);
    assertThat(passwordWorks("alice", PASSWORD)).isEqualTo(calls.getFirst().answer());
    assertThat(mailTo(alice.email())).hasSize(1);
  }

  @Test
  void aLinkThatDiesWhileItIsUsedChangesNothing() {
    for (String change :
        List.of(
            "locked=true",
            "email_recovery=false",
            "sessions_revoked_at=now()",
            "email='alice@example.net'")) {
      db.update("DELETE FROM g_user");
      var alice = given.member("alice");
      String token = given.passwordResetLink(alice);

      try (var lock = hold(alice)) {
        var password = lock.next(() -> finished(token));
        var passkey = lock.next(() -> setUpPasskey(browser(), token).location() != null);
        lock.db().update("UPDATE g_user SET " + change + " WHERE user_id=?", alice.uuid());
        lock.commit();

        assertThat(Stream.of(password, passkey).map(Background::answer))
            .as(change)
            .containsExactly(false, false);
      }
      db.update("UPDATE g_user SET locked=false");
      assertThat(passwordWorks("alice", Given.PASSWORD)).as(change).isTrue();
    }
  }

  @Test
  void nothingIsChangedWhenTheOwnerCannotBeTold() {
    var alice = given.member("alice");
    given.passkey(alice);
    var elsewhere = signIn(alice);
    String token = given.passwordResetLink(alice);
    redis.opsForValue().set("throttle:totp:" + alice.id(), "11");

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      var refused = refused(() -> finish(browser(), newPassword(token)));
      assertThat(refused.code()).isEqualTo("internal");
    }

    assertThat(passwordWorks("alice", Given.PASSWORD)).isTrue();
    assertThat(count("user_credentials")).isEqualTo(1);
    assertThat(elsewhere.session().hasUser()).isTrue();
    assertThat(redis.hasKey("throttle:totp:" + alice.id())).isTrue();
    assertThat(finished(token)).isTrue();
  }

  private boolean finished(String token) {
    try {
      finish(browser(), newPassword(token));
      return true;
    } catch (Refused refused) {
      assertThat(refused.text()).isEqualTo(DEAD_LINK);
      return false;
    }
  }

  private void assertThatTheLinkIsDead(String token) {
    var options = openReset(token, browser());
    assertThat(options.getValid()).isFalse();
    assertThat(options.getCanSetUpPasskey()).isFalse();
    var refused = refused(() -> finish(browser(), newPassword(token)));
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(DEAD_LINK);
  }

  private boolean startsRecovery(String token) {
    return browser()
        .rpc(AdminRecoveryServiceRpc.class)
        .getAdminRecovery(GetAdminRecoveryRequest.newBuilder().setToken(token).build())
        .getValid();
  }

  private static Page setUpPasskey(Browser browser, String token) {
    return browser.post("/forgot-password/finalize/passkey", "token", token);
  }
}
