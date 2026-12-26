package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.SignInSetupReason;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import org.junit.jupiter.api.Test;

class SigningInWithRecoveryKeyTest extends SignInMethodsFixture {

  private static final String REFUSED = "/login/recovery?error";

  @Test
  void theKeyClearsTheOldWaysToSignInAndStartsASetup() {
    var alice = given.member("alice");
    given.passkey(alice);
    givenApp(alice);
    givenRecoveryKey(alice);
    givenGrant(alice);
    var elsewhere = signIn(alice);

    var setup = setUpWithRecoveryKey(alice);

    assertThat(setup.show().getReason())
        .isEqualTo(SignInSetupReason.SIGN_IN_SETUP_REASON_RECOVERY_KEY);
    var after = stored(alice);
    assertThat(after.password()).isNull();
    assertThat(after.passkeys()).isEmpty();
    assertThat(after.app()).isNull();
    assertThat(after.emailRecovery()).isTrue();
    assertThat(isSignedIn(elsewhere)).isFalse();
    assertThat(hasGrant(alice)).isFalse();
    assertThat(isSignedIn(setup.browser())).isFalse();
    assertThat(notices(alice))
        .containsExactly(
            "Your recovery key was used. Your sign-in credentials and sessions were revoked.");
  }

  @Test
  void theSetupGetsItsOwnSession() {
    givenRecoveryKey(given.member("alice"));
    var browser = browser();
    browser.csrf();
    String anonymousSession = browser.sessionId();

    useRecoveryKey(browser, "alice", KEY);

    assertThat(browser.sessionId()).isNotEqualTo(anonymousSession);
  }

  @Test
  void theKeyWorksWithCidOrEmailAndHoweverItIsTyped() {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
    String sloppy = KEY.toLowerCase().replace("0", "o").replace("1", "i").replace(" ", "-");

    for (String username : List.of("alice", " ALICE ", "Alice@Example.org")) {
      assertThat(useRecoveryKey(browser(), username, sloppy).location())
          .as(username)
          .endsWith("/sign-in-setup");
    }
  }

  @Test
  void aWrongKeyOrSomeoneElsesKeyChangesNothing() {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
    var bruno = given.member("bruno");
    var before = List.of(stored(alice), stored(bruno));

    assertRefused("alice", "Z".repeat(64));
    assertRefused("alice", KEY.substring(1));
    assertRefused("alice", "");
    assertRefused("bruno", KEY);
    assertRefused("nobody", KEY);
    assertRefused("not a cid", KEY);

    assertThat(List.of(stored(alice), stored(bruno))).isEqualTo(before);
    assertThat(enterPassword(browser(), alice, Given.PASSWORD).location()).doesNotContain("error");
  }

  @Test
  void aLockedAccountOrAnAdminHasNoUseForAKey() {
    var locked = given.lockedMember("alice");
    givenRecoveryKey(locked);
    var admin = given.admin("bruno");
    givenRecoveryKey(admin);
    var before = List.of(stored(locked), stored(admin));

    assertRefused("alice", KEY);
    assertRefused("bruno", KEY);

    assertThat(List.of(stored(locked), stored(admin))).isEqualTo(before);
  }

  @Test
  void theKeyWorksAgainUntilANewWayToSignInIsSaved() {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
    var first = setUpWithRecoveryKey(alice);

    var second = setUpWithRecoveryKey(alice);

    assertThat(refused(first::show).location()).isEqualTo("/login?sign-in-setup-expired");
    second.setPassword();
    assertRefused("alice", KEY);
  }

  @Test
  void theWrongCodesOfTheDayAreForgiven() {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
    givenWrongCodes(alice);

    setUpWithRecoveryKey(alice);

    assertThat(redis.keys("throttle:*" + alice.id())).isEmpty();
  }

  @Test
  void twoBrowsersWithTheKeyGetOneSetupThatWorks() throws Exception {
    var alice = given.member("alice");
    givenRecoveryKey(alice);

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var one = inBackground(() -> setUpWithRecoveryKey(alice));
      var two = inBackground(() -> setUpWithRecoveryKey(alice));
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(List.of(works(one.answer()), works(two.answer())))
          .containsExactlyInAnyOrder(true, false);
    }
  }

  @Test
  void aKeyThatStoppedCountingWhileItWasUsedIsRefused() throws Exception {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
    var bruno = given.member("bruno");
    givenRecoveryKey(bruno);

    assertRefusedAfter("DELETE FROM g_user_recovery_key WHERE user_id=?", alice);
    assertRefusedAfter("INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now())", bruno);

    assertThat(stored(alice).password()).isNotNull();
    assertThat(stored(bruno).password()).isNotNull();
  }

  private void assertRefusedAfter(String change, Person person) throws Exception {
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", person.uuid())) {
      var call = inBackground(() -> useRecoveryKey(browser(), person.cid(), KEY));
      lock.awaitWaiter();
      lock.db().update(change, person.uuid());
      lock.commit();

      assertThat(call.answer().location()).as(change).endsWith(REFUSED);
    }
  }

  private void assertRefused(String username, String key) {
    var browser = browser();
    assertThat(useRecoveryKey(browser, username, key).location()).as(username).endsWith(REFUSED);
    assertThat(refused(new SetupPage(browser)::show).location()).startsWith("/login?");
  }

  private static boolean works(SetupPage setup) {
    try {
      setup.show();
      return true;
    } catch (Refused expired) {
      return false;
    }
  }

  private void givenWrongCodes(Person person) {
    for (String limit : List.of("totp:", "sign-in-email-code:", "sign-in-email-mail:")) {
      redis.opsForValue().set("throttle:" + limit + person.id(), "10");
    }
  }
}
