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
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    givenGrant(alice);
    var elsewhere = signIn(alice);
    var bruno = given.member("bruno");
    given.passkey(bruno);
    var ofBruno = stored(bruno);

    var setup = setUpWithRecoveryKey(alice);

    assertThat(setup.show().getReason())
        .isEqualTo(SignInSetupReason.SIGN_IN_SETUP_REASON_RECOVERY_KEY);
    var after = stored(alice);
    assertThat(after.password()).isNull();
    assertThat(after.passkeys()).isEmpty();
    assertThat(after.app()).isNull();
    assertThat(after.emailRecovery()).isTrue();
    assertThat(elsewhere.isSignedIn()).isFalse();
    assertThat(hasGrant(alice)).isFalse();
    assertThat(stored(bruno)).isEqualTo(ofBruno);
    assertThat(setup.browser().isSignedIn()).isFalse();
    assertThat(notices(alice))
        .containsExactly(
            "Your recovery key was used. Your sign-in credentials and sessions were revoked.");
  }

  @Test
  void theSetupGetsItsOwnSession() {
    given.recoveryKey(given.member("alice"));
    var browser = browser();
    assertThat(browser.get("/login/recovery").status()).isEqualTo(200);
    browser.csrf();
    String anonymousSession = browser.sessionId();

    useRecoveryKey(browser, "alice", Given.RECOVERY_KEY);

    assertThat(browser.sessionId()).isNotEqualTo(anonymousSession);
  }

  @Test
  void theKeyWorksWithCidOrEmailAndHoweverItIsTyped() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    String sloppy =
        Given.RECOVERY_KEY.toLowerCase().replace("0", "o").replace("1", "i").replace(" ", "-");

    for (String username : List.of("alice", " ALICE ", "Alice@Example.org")) {
      assertThat(useRecoveryKey(browser(), username, sloppy).location())
          .as(username)
          .endsWith("/sign-in-setup");
    }
  }

  @Test
  void aWrongKeyOrSomeoneElsesKeyChangesNothing() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var bruno = given.member("bruno");
    var before = List.of(stored(alice), stored(bruno));

    assertRefused("alice", "Z".repeat(64));
    assertRefused("alice", Given.RECOVERY_KEY.substring(1));
    assertRefused("alice", "");
    assertRefused("bruno", Given.RECOVERY_KEY);
    assertRefused("nobody", Given.RECOVERY_KEY);
    assertRefused("not a cid", Given.RECOVERY_KEY);
    assertThat(browser().post("/login/recovery").path()).isEqualTo(REFUSED);

    assertThat(List.of(stored(alice), stored(bruno))).isEqualTo(before);
    assertThat(browser().enterPassword(alice.cid(), Given.PASSWORD).location())
        .doesNotContain("error");
  }

  @Test
  void aLockedAccountOrAnAdminHasNoUseForAKey() {
    var locked = given.lockedMember("alice");
    given.recoveryKey(locked);
    var admin = given.admin("bruno");
    given.recoveryKey(admin);
    var before = List.of(stored(locked), stored(admin));

    assertRefused("alice", Given.RECOVERY_KEY);
    assertRefused("bruno", Given.RECOVERY_KEY);

    assertThat(List.of(stored(locked), stored(admin))).isEqualTo(before);
  }

  @Test
  void theKeyWorksAgainUntilANewWayToSignInIsSaved() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var first = setUpWithRecoveryKey(alice);

    var second = setUpWithRecoveryKey(alice);

    assertThat(refused(first::show).location()).isEqualTo("/login?sign-in-setup-expired");
    second.setPassword();
    assertRefused("alice", Given.RECOVERY_KEY);
  }

  @Test
  void theWrongCodesOfTheDayAreForgiven() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenWrongCodes(alice);

    setUpWithRecoveryKey(alice);

    assertThat(redis.keys("throttle:*" + alice.id())).isEmpty();
  }

  @Test
  void twoBrowsersWithTheKeyGetOneSetupThatWorks() {
    var alice = given.member("alice");
    given.recoveryKey(alice);

    var calls =
        hold(alice).inOrder(() -> setUpWithRecoveryKey(alice), () -> setUpWithRecoveryKey(alice));

    assertThat(calls).extracting(setup -> works(setup.answer())).containsExactly(false, true);
  }

  @Test
  void aKeyThatStoppedCountingWhileItWasUsedIsRefused() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var bruno = given.member("bruno");
    given.recoveryKey(bruno);
    var carol = given.member("carol");
    given.recoveryKey(carol);

    assertRefusedAfter("DELETE FROM g_user_recovery_key WHERE user_id=?", alice);
    assertRefusedAfter("INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now())", bruno);
    assertRefusedAfter("UPDATE g_user SET locked=true WHERE user_id=?", carol);

    assertThat(stored(alice).password()).isNotNull();
    assertThat(stored(bruno).password()).isNotNull();
    assertThat(stored(carol).password()).isNotNull();
  }

  private void assertRefusedAfter(String change, Person person) {
    var call =
        hold(person)
            .during(
                () -> useRecoveryKey(browser(), person.cid(), Given.RECOVERY_KEY),
                other -> other.update(change, person.uuid()));

    assertThat(call.location()).as(change).endsWith(REFUSED);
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
