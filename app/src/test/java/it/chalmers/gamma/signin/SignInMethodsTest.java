package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ConfirmRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.ConfirmTotpRequest;
import it.chalmers.gamma.rpc.v1.CreateRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.DisableEmailRecoveryRequest;
import it.chalmers.gamma.rpc.v1.EnableEmailRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.GetSignInMethodsRequest;
import it.chalmers.gamma.rpc.v1.GetTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.GetUserAccountRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.RecoveryKeyPurpose;
import it.chalmers.gamma.rpc.v1.RemovePasskeyRequest;
import it.chalmers.gamma.rpc.v1.SignInMethodsServiceRpc;
import it.chalmers.gamma.rpc.v1.StartTotpSetupRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** The page where someone chooses how they sign in. */
class SignInMethodsTest extends SignInTest {

  private static final String DONE = "/me/security?done=totp-enabled";

  @Test
  void theAppIsTurnedOnOnceARecoveryKeyIsSaved() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var methods = browser.rpc(SignInMethodsServiceRpc.class);
    String secret = startTotp(methods);

    assertThat(confirmTotp(methods, totp(secret))).isEqualTo("/me/security/recovery-key");
    assertThat(isOn(alice)).isFalse();
    var shown = methods.getRecoveryKey(GetRecoveryKeyRequest.getDefaultInstance());
    assertThat(shown.getPurpose()).isEqualTo(RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_ENABLE_TOTP);
    var wrong = refused(() -> confirmKey(methods, "wrong"));
    assertThat(wrong.fields())
        .containsEntry(
            "recoveryKey",
            "That isn't the recovery key. Check what you saved, or go back to see it again.");
    assertThat(confirmKey(methods, shown.getRecoveryKey())).isEqualTo(DONE);

    assertThat(isOn(alice)).isTrue();
    assertThat(isSignedIn(browser)).isTrue();
    var later = withPassword(alice);
    forgetUsedTotpCodes(alice);
    enterTotp(later, totp(secret));
    assertThat(isSignedIn(later)).isTrue();
    assertThat(lastMailTo(alice.email()).body())
        .contains("Your authenticator app was set up or replaced.");
  }

  @Test
  void aRecoveryKeyFromBeforeIsEnoughForTheApp() {
    var alice = given.member("alice");
    recoveryKey(alice);
    var methods = signIn(alice).rpc(SignInMethodsServiceRpc.class);
    String secret = startTotp(methods);

    assertThat(confirmTotp(methods, totp(secret))).isEqualTo(DONE);

    assertThat(isOn(alice)).isTrue();
  }

  @Test
  void aRecoveryKeyThatIsRemovedMeanwhileHasToBeReplacedFirst() throws Exception {
    var alice = given.member("alice");
    recoveryKey(alice);
    var methods = signIn(alice).rpc(SignInMethodsServiceRpc.class);
    String secret = startTotp(methods);

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> confirmTotp(methods, totp(secret)));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_user_recovery_key WHERE user_id=?", alice.uuid());
      lock.commit();
      assertThat(answer.answer()).isEqualTo("/me/security/recovery-key");
    }

    assertThat(isOn(alice)).isFalse();
  }

  @Test
  void aSessionThatIsRevokedMeanwhileTurnsNothingOn() throws Exception {
    var alice = given.member("alice");
    recoveryKey(alice);
    var browser = signIn(alice);
    var methods = browser.rpc(SignInMethodsServiceRpc.class);
    String secret = startTotp(methods);

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> confirmTotp(methods, totp(secret)));
      lock.awaitWaiter();
      lock.db().update("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", alice.uuid());
      lock.commit();
      assertThat(refused(answer::answer).code()).isEqualTo("permission_denied");
    }

    assertThat(isOn(alice)).isFalse();
    assertThat(isSignedIn(browser)).isFalse();
    enterPassword(browser, alice);
    assertThat(path(browser.get("/"))).isEqualTo("/login/email");
  }

  @Test
  void theCodeOfTheNewAppCountsFromWhenItWasChecked() throws Exception {
    var alice = given.member("alice");
    recoveryKey(alice);
    var browser = signIn(alice);
    var methods = browser.rpc(SignInMethodsServiceRpc.class);
    String secret = startTotp(methods);
    Instant checked;

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> confirmTotp(methods, totp(secret)));
      lock.awaitWaiter();
      checked = Instant.now();
      lock.commit();
      assertThat(answer.answer()).isEqualTo(DONE);
    }

    assertThat(stored(browser).shownAt("FACTOR_TOTP")).isBefore(checked);
  }

  @Test
  void aWrongCodeDoesNotTurnTheAppOn() {
    var alice = given.member("alice");
    var methods = signIn(alice).rpc(SignInMethodsServiceRpc.class);
    startTotp(methods);

    var refused = refused(() -> confirmTotp(methods, "wrong"));

    assertThat(refused.fields())
        .containsEntry(
            "code",
            "That code wasn't right. Check that the app shows Gamma, wait for a new code and try"
                + " again.");
    assertThat(isOn(alice)).isFalse();
  }

  @Test
  void theAppAndTheRecoveryKeyAreNotForAdminsOrThePasswordless() {
    var admin = signIn(given.admin("adam")).rpc(SignInMethodsServiceRpc.class);
    var member = given.member("paul");
    passwordless(member);
    var passwordless = signIn(member).rpc(SignInMethodsServiceRpc.class);
    var start = StartTotpSetupRequest.getDefaultInstance();

    assertThat(admin.startTotpSetup(start).getLocation())
        .isEqualTo("/me/security?error=totp-unavailable");
    assertThat(passwordless.startTotpSetup(start).getLocation())
        .isEqualTo("/me/security?error=totp-unavailable");
    assertThat(admin.createRecoveryKey(CreateRecoveryKeyRequest.getDefaultInstance()).getLocation())
        .isEqualTo("/me/security?error=recovery-key-unavailable");
    assertThat(
            admin
                .disableEmailRecovery(DisableEmailRecoveryRequest.getDefaultInstance())
                .getLocation())
        .isEqualTo("/me/security?error=recovery-key-unavailable");
  }

  @Test
  void someoneWhoLosesThePasswordDuringTheSetupCanNotFinishIt() {
    var alice = given.member("alice");
    recoveryKey(alice);
    var browser = signIn(alice, Duration.ZERO, Factor.values());
    var methods = browser.rpc(SignInMethodsServiceRpc.class);
    String secret = startTotp(methods);

    passwordless(alice);

    assertThat(confirmTotp(methods, totp(secret))).isEqualTo("/me/security?error=totp-unavailable");
    assertThat(isOn(alice)).isFalse();
  }

  @Test
  void recoveryByEmailNeedsAnAddressThatIsVerified() {
    var alice = given.member("alice");
    db.update(
        "UPDATE g_user SET email_recovery=false,email_recovery_requires_verification=true WHERE user_id=?",
        alice.uuid());
    var methods = signIn(alice).rpc(SignInMethodsServiceRpc.class);
    var enable = EnableEmailRecoveryRequest.getDefaultInstance();

    assertThat(methods.enableEmailRecovery(enable).getLocation())
        .isEqualTo("/me/security?error=recovery-email-unverified");
    assertThat(
            methods
                .getSignInMethods(GetSignInMethodsRequest.getDefaultInstance())
                .getEmailRecovery())
        .isFalse();

    db.update("UPDATE g_user SET email_recovery_requires_verification=false");
    assertThat(methods.enableEmailRecovery(enable).getLocation())
        .isEqualTo("/me/security?done=email-recovery-enabled");
  }

  @Test
  void thePageShowsOnlyMyOwnWaysToSignIn() {
    var alice = given.member("alice");
    db.update("UPDATE g_user SET email_recovery_requires_verification=true");
    for (int i = 0; i < 5; i++) given.passkey(alice);
    given.passkey(given.member("bruno"));
    var methods = signIn(alice).rpc(SignInMethodsServiceRpc.class);
    methods.getSignInMethods(GetSignInMethodsRequest.getDefaultInstance());

    var mine =
        withinQueries(
            2, () -> methods.getSignInMethods(GetSignInMethodsRequest.getDefaultInstance()));

    assertThat(mine.getPasskeysList())
        .hasSize(5)
        .allMatch(key -> key.getLabel().equals("Phone of alice"));
    assertThat(mine.getHasPassword()).isTrue();
    assertThat(mine.getAdmin()).isFalse();
    assertThat(mine.getTotpEnabled()).isFalse();
    assertThat(mine.getHasRecoveryKey()).isFalse();
    assertThat(mine.getEmailRecovery()).isFalse();
    assertThat(mine.getRecoveryEmailUnverified()).isTrue();
  }

  @Test
  void anAdminSeesHowSomeoneSignsInButNoKeys() {
    var alice = memberWithTotp("alice");
    recoveryKey(alice);
    var admin = given.admin("adam");
    var people = signIn(admin).rpc(PeopleServiceRpc.class);

    var ofMember = people.getUserAccount(account(alice)).getSignInMethods();
    var ofAdmin = people.getUserAccount(account(admin)).getSignInMethods();

    assertThat(ofMember.getHasPassword()).isTrue();
    assertThat(ofMember.getAuthenticatorApp()).isTrue();
    assertThat(ofMember.getRecoveryKey()).isTrue();
    assertThat(ofMember.getEmailRecovery()).isTrue();
    assertThat(ofMember.getPasskeys()).isZero();
    assertThat(ofAdmin.getPasskeys()).isEqualTo(1);
    assertThat(ofAdmin.getEmailRecovery()).isFalse();
  }

  @Test
  void removingAPasskeySignsOutEverywhereAndEndsIt() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    var laptop = given.passkey(alice);
    var browser = signIn(alice);
    var elsewhere = signIn(alice);

    var ended = refused(() -> remove(browser, phone.credentialId()));

    assertThat(ended.sessionEnded()).isTrue();
    assertThat(ended.location()).isEqualTo("/login?security-changed");
    assertThat(isSignedIn(browser)).isFalse();
    assertThat(isSignedIn(elsewhere)).isFalse();
    assertThat(phone.signIn(browser()).status()).isEqualTo(401);
    assertThat(laptop.signIn(browser()).status()).isEqualTo(200);
  }

  @Test
  void aPasskeyOfSomeoneElseIsNotRemoved() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.passkey(alice);
    var brunosPhone = given.passkey(given.member("bruno"));
    var elsewhere = signIn(alice);

    var ended = refused(() -> remove(signIn(alice), brunosPhone.credentialId()));

    assertThat(ended.location()).isEqualTo("/login?security-changed");
    assertThat(brunosPhone.signIn(browser()).status()).isEqualTo(200);
    assertThat(isSignedIn(elsewhere)).isTrue();
  }

  private static String startTotp(SignInMethodsServiceRpc methods) {
    assertThat(methods.startTotpSetup(StartTotpSetupRequest.getDefaultInstance()).getLocation())
        .isEqualTo("/me/security/totp");
    return methods
        .getTotpSetup(GetTotpSetupRequest.getDefaultInstance())
        .getSecret()
        .replace(" ", "");
  }

  private static String confirmTotp(SignInMethodsServiceRpc methods, String code) {
    return methods.confirmTotp(ConfirmTotpRequest.newBuilder().setCode(code).build()).getLocation();
  }

  private static String confirmKey(SignInMethodsServiceRpc methods, String key) {
    return methods
        .confirmRecoveryKey(ConfirmRecoveryKeyRequest.newBuilder().setRecoveryKey(key).build())
        .getLocation();
  }

  private static void remove(Browser browser, String credentialId) {
    browser
        .rpc(SignInMethodsServiceRpc.class)
        .removePasskey(RemovePasskeyRequest.newBuilder().setCredentialId(credentialId).build());
  }

  private static GetUserAccountRequest account(Person person) {
    return GetUserAccountRequest.newBuilder().setId(person.id()).build();
  }

  private boolean isOn(Person person) {
    return db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM g_user_totp WHERE user_id=?)", Boolean.class, person.uuid());
  }
}
