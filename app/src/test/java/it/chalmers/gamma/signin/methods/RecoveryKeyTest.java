package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.RecoveryKeyPurpose;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RecoveryKeyTest extends SignInMethodsFixture {

  private static final String PAGE = "/me/security";
  private static final String KEY_PAGE = "/me/security/recovery-key";
  private static final String REPLACED = "/me/security?done=recovery-key-replaced";
  private static final String UNAVAILABLE = "/me/security?error=recovery-key-unavailable";

  @Test
  void aNewKeyIsShownButNotSavedUntilItIsTypedBack() {
    var alice = given.member("alice");
    var page = securityPage(alice);

    assertThat(page.startRecoveryKey()).isEqualTo(KEY_PAGE);

    var shown = page.showRecoveryKey();
    assertThat(shown.getRecoveryKey()).matches("([0-9A-HJKMNP-TV-Z]{4} ){15}[0-9A-HJKMNP-TV-Z]{4}");
    assertThat(shown.getPurpose()).isEqualTo(RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_REPLACE);
    assertThat(page.showRecoveryKey()).isEqualTo(shown);
    assertThat(page.askForRecoveryKey()).isEmpty();
    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void theKeyTypedBackInAnyWayIsSavedAndForgottenByTheBrowser() {
    var alice = given.member("alice");
    var page = securityPage(alice);
    page.startRecoveryKey();
    String key = page.showRecoveryKey().getRecoveryKey();

    String typed =
        key.replace(" ", "-").replace('0', 'o').replace('1', 'l').toLowerCase(Locale.ROOT);
    assertThat(page.confirmRecoveryKey(typed)).isEqualTo(REPLACED);

    assertThat(page.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(page.show().getHasRecoveryKey()).isTrue();
    assertThat(notices(alice)).containsExactly("Your recovery key was replaced.");
    assertThat(useRecoveryKey(browser(), "alice", key).location()).endsWith("/sign-in-setup");
  }

  @Test
  void onlyTheShownKeyIsAccepted() {
    var alice = given.member("alice");
    var page = securityPage(alice);
    page.startRecoveryKey();
    String key = page.showRecoveryKey().getRecoveryKey();

    var refused = refused(() -> page.confirmRecoveryKey(Given.RECOVERY_KEY));

    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "recoveryKey",
                "That isn't the recovery key. Check what you saved, or go back to see it again."));
    assertThat(stored(alice).recoveryKey()).isNull();
    assertThat(page.confirmRecoveryKey(key)).isEqualTo(REPLACED);
  }

  @Test
  void aReplacedKeyStopsWorking() {
    var alice = given.member("alice");
    given.recoveryKey(alice);

    replaceKey(alice);

    assertThat(useRecoveryKey(browser(), "alice", Given.RECOVERY_KEY).location())
        .endsWith("/login/recovery?error");
  }

  @Test
  void aReplacedKeyIsShownWithItsOwnDay() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    db.update("UPDATE g_user_recovery_key SET created_at='2020-01-01 12:00'");
    assertThat(securityPage(alice).show().getRecoveryKeyCreated()).isEqualTo("2020-01-01");

    replaceKey(alice);

    assertThat(securityPage(alice).show().getRecoveryKeyCreated()).isGreaterThan("2020-01-01");
  }

  @Test
  void aCancelledKeyIsForgottenTogetherWithAnAppSetup() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var before = stored(alice);
    var page = securityPage(alice);
    page.startApp();
    page.startRecoveryKey();
    String key = page.showRecoveryKey().getRecoveryKey();

    assertThat(page.cancelRecoveryKey()).isEqualTo(PAGE);

    assertThat(page.confirmRecoveryKey(key)).isEqualTo(PAGE);
    assertThat(page.showApp().getLocation()).isEqualTo(PAGE);
    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void withoutAStartedKeyThereIsNothingToSee() {
    var page = securityPage(given.member("alice"));

    assertThat(page.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(page.showRecoveryKey().getRecoveryKey()).isEmpty();
    assertThat(page.askForRecoveryKey()).isEqualTo(PAGE);
    assertThat(page.confirmRecoveryKey("")).isEqualTo(PAGE);
  }

  @Test
  void aKeyThatAnotherUserStartedInTheSameBrowserIsForgotten() {
    var browser = signIn(given.member("alice"));
    var page = new SecurityPage(browser);
    page.startRecoveryKey();
    String key = page.showRecoveryKey().getRecoveryKey();
    var bruno = given.member("bruno");
    given.passkey(bruno).signIn(browser);
    assertThat(browser.session().getUser().getCid()).isEqualTo("bruno");

    assertThat(page.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(page.confirmRecoveryKey(key)).isEqualTo(PAGE);

    assertThat(stored(bruno).recoveryKey()).isNull();
  }

  @Test
  void aKeyOfSettingUpSignInIsNotSavedHere() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var setup = setUpWithRecoveryKey(alice);
    setup.startRecoveryKey();
    String key = setup.showRecoveryKey().getRecoveryKey();
    var before = stored(alice).recoveryKey();
    given.passkey(alice).signIn(setup.browser());
    var page = new SecurityPage(setup.browser());

    assertThat(page.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(page.askForRecoveryKey()).isEqualTo(PAGE);
    assertThat(page.confirmRecoveryKey(key)).isEqualTo(PAGE);

    assertThat(stored(alice).recoveryKey()).isEqualTo(before);
  }

  @Test
  void anAdminHasNoRecoveryKey() {
    var alice = given.admin("alice");
    var before = stored(alice);
    var page = securityPage(alice);

    assertThat(page.startRecoveryKey()).isEqualTo(UNAVAILABLE);
    assertThat(page.turnOffEmailRecovery()).isEqualTo(UNAVAILABLE);

    assertThat(page.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void aStartedKeyIsDroppedWhenTheUserBecomesAnAdmin() {
    var alice = given.member("alice");
    given.passkey(alice);
    var shown = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    var asked = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    var typed = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    shown.startRecoveryKey();
    asked.startRecoveryKey();
    typed.startRecoveryKey();
    String key = typed.showRecoveryKey().getRecoveryKey();
    given.adminRights(alice);

    assertThat(shown.showRecoveryKey().getLocation()).isEqualTo(UNAVAILABLE);
    assertThat(asked.askForRecoveryKey()).isEqualTo(UNAVAILABLE);
    assertThat(typed.confirmRecoveryKey(key)).isEqualTo(UNAVAILABLE);

    assertThat(shown.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(asked.askForRecoveryKey()).isEqualTo(PAGE);
    assertThat(typed.confirmRecoveryKey(key)).isEqualTo(PAGE);
    assertThat(stored(alice).recoveryKey()).isNull();
  }

  private void replaceKey(Person person) {
    var page = securityPage(person);
    page.startRecoveryKey();
    assertThat(page.confirmRecoveryKey(page.showRecoveryKey().getRecoveryKey()))
        .isEqualTo(REPLACED);
  }
}
