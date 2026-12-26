package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupResponse;
import it.chalmers.gamma.rpc.v1.SetSignInSetupPasswordRequest;
import it.chalmers.gamma.rpc.v1.SignInSetupReason;
import it.chalmers.gamma.rpc.v1.SignInSetupServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RecoveryKeyTest extends SignInTest {

  @Test
  void theKeyReplacesEveryWayToSignIn() {
    var alice = memberWithTotp("alice");
    given.passkey(alice);
    recoveryKey(alice);
    var brunosPhone = given.passkey(given.member("bruno"));
    var elsewhere = signIn(alice);
    var browser = browser();

    assertThat(browser.get("/login/recovery").status()).isEqualTo(200);
    var answer = enter(browser, "alice", RECOVERY_KEY);

    assertThat(path(answer)).isEqualTo("/sign-in-setup");
    var setup = setup(browser);
    assertThat(setup.getCid()).isEqualTo("alice");
    assertThat(setup.getReason()).isEqualTo(SignInSetupReason.SIGN_IN_SETUP_REASON_RECOVERY_KEY);
    assertThat(setup.getDone()).isFalse();
    assertThat(count("g_user_totp")).isZero();
    assertThat(count("user_credentials")).isEqualTo(1);
    assertThat(brunosPhone.signIn(browser()).status()).isEqualTo(200);
    assertThat(isSignedIn(elsewhere)).isFalse();
    assertThat(path(enterPassword(browser(), alice))).isEqualTo("/login?error");
    var mail = lastMailTo(alice.email());
    assertThat(mail.subject())
        .isEqualTo("Your sign-in security at the IT division of Chalmers changed");
    assertThat(mail.body())
        .contains(
            "Your recovery key was used. Your sign-in credentials and sessions were revoked.");
  }

  @ParameterizedTest
  @ValueSource(strings = {" ALICE ", "Alice@Example.org"})
  void theKeyMayBeTypedLikePeopleReadIt(String username) {
    var alice = given.member("alice");
    recoveryKey(alice);
    String typed =
        RECOVERY_KEY.toLowerCase().replace('0', 'o').replace('1', 'l').replaceAll("(....)", "$1 ");

    assertThat(path(enter(browser(), username, typed))).isEqualTo("/sign-in-setup");
  }

  @Test
  void whatWasTypedIsNotKeptWhenItWasWrong() {
    var alice = memberWithTotp("alice");
    recoveryKey(alice);
    var browser = withPassword(alice);

    enter(browser, "alicia", RECOVERY_KEY);
    enterTotp(browser, "000000");

    assertThat(stored(browser).text()).doesNotContain(RECOVERY_KEY).doesNotContain("000000");
  }

  @Test
  void everyFailureLooksTheSameAndChangesNothing() {
    var alice = given.member("alice");
    recoveryKey(alice);
    var locked = given.lockedMember("bruno");
    recoveryKey(locked);
    var admin = given.admin("adam");
    recoveryKey(admin);
    given.member("cecil");

    assertThat(
            new String[] {
              path(enter(browser(), "alice", RECOVERY_KEY.replace('Z', 'Y'))),
              path(enter(browser(), "alice", RECOVERY_KEY.substring(1))),
              path(enter(browser(), "alice", "")),
              path(enter(browser(), "nobody", RECOVERY_KEY)),
              path(enter(browser(), "not a name", RECOVERY_KEY)),
              path(enter(browser(), "cecil", RECOVERY_KEY)),
              path(enter(browser(), "bruno", RECOVERY_KEY)),
              path(enter(browser(), "adam", RECOVERY_KEY)),
              path(browser().post("/login/recovery"))
            })
        .containsOnly("/login/recovery?error");
    assertThat(
            db.queryForObject(
                "SELECT count(*) FROM g_user WHERE password IS NULL OR session_generation>0",
                Integer.class))
        .isZero();
    assertThat(isSignedIn(signIn(admin))).isTrue();
  }

  @Test
  void theKeyLiftsTheLimitsOnWrongCodes() {
    var alice = given.member("alice");
    recoveryKey(alice);
    throttle("totp:" + alice.id(), 10);
    throttle("sign-in-email-code:" + alice.id(), 10);
    throttle("sign-in-email-mail:" + alice.id(), 10);

    enter(browser(), "alice", RECOVERY_KEY);

    assertThat(redis.keys("throttle:*" + alice.id())).isEmpty();
  }

  @Test
  void theKeyWorksUntilANewWayToSignInIsSaved() {
    var alice = given.member("alice");
    recoveryKey(alice);
    enter(browser(), "alice", RECOVERY_KEY);
    var browser = browser();

    assertThat(path(enter(browser, "alice", RECOVERY_KEY))).isEqualTo("/sign-in-setup");
    browser
        .rpc(SignInSetupServiceRpc.class)
        .setSignInSetupPassword(
            SetSignInSetupPasswordRequest.newBuilder()
                .setNewPassword("another long password")
                .setConfirmPassword("another long password")
                .build());

    assertThat(path(enter(browser(), "alice", RECOVERY_KEY))).isEqualTo("/login/recovery?error");
  }

  @Test
  void nothingIsLostWhenTheOwnerCanNotBeTold() throws Exception {
    var alice = given.member("alice");
    recoveryKey(alice);
    var elsewhere = signIn(alice);

    try (var broken = noMailCanBeQueued()) {
      assertThat(enter(browser(), "alice", RECOVERY_KEY).status()).isEqualTo(500);
    }

    assertThat(isSignedIn(elsewhere)).isTrue();
    assertThat(path(enterPassword(browser(), alice))).isEqualTo("/");
  }

  @Test
  void theKeyOfAnAccountThatIsLockedMeanwhileIsRefused() throws Exception {
    var alice = given.member("alice");
    recoveryKey(alice);

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> enter(browser(), "alice", RECOVERY_KEY));
      lock.awaitWaiter();
      lock.db().update("UPDATE g_user SET locked=true WHERE user_id=?", alice.uuid());
      lock.commit();
      assertThat(path(answer.answer())).isEqualTo("/login/recovery?error");
    }

    assertThat(hasPassword(alice)).isTrue();
  }

  @Test
  void theKeyOfSomeoneWhoBecomesAnAdminMeanwhileIsRefused() throws Exception {
    var alice = given.member("alice");
    recoveryKey(alice);

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> enter(browser(), "alice", RECOVERY_KEY));
      lock.awaitWaiter();
      lock.db()
          .update("INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now())", alice.uuid());
      lock.commit();
      assertThat(path(answer.answer())).isEqualTo("/login/recovery?error");
    }

    assertThat(hasPassword(alice)).isTrue();
  }

  private static Page enter(Browser browser, String username, String key) {
    return browser.post("/login/recovery", "username", username, "recoveryKey", key);
  }

  private static GetSignInSetupResponse setup(Browser browser) {
    return browser
        .rpc(SignInSetupServiceRpc.class)
        .getSignInSetup(GetSignInSetupRequest.getDefaultInstance());
  }

  private int count(String table) {
    return db.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  private boolean hasPassword(Person person) {
    return db.queryForObject(
        "SELECT password IS NOT NULL FROM g_user WHERE user_id=?", Boolean.class, person.uuid());
  }
}
