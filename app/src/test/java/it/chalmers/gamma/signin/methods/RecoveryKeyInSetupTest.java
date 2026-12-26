package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Given;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RecoveryKeyInSetupTest extends SignInMethodsFixture {

  private static final String PAGE = "/sign-in-setup";
  private static final String KEY_PAGE = "/sign-in-setup/recovery-key";

  @Test
  void onlyTheShownKeyTypedBackIsSaved() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);

    assertThat(setup.startRecoveryKey()).isEqualTo(KEY_PAGE);
    String key = setup.showRecoveryKey().getRecoveryKey();
    assertThat(key).matches("(\\w{4} ){15}\\w{4}");
    assertThat(setup.askForRecoveryKey()).isEmpty();
    assertThat(refused(() -> setup.confirmRecoveryKey(Given.RECOVERY_KEY)).fields())
        .isEqualTo(
            Map.of(
                "recoveryKey",
                "That isn't the recovery key. Check what you saved, or go back to see it again."));
    assertThat(stored(alice).recoveryKey()).isNull();

    assertThat(setup.confirmRecoveryKey(key.toLowerCase())).isEqualTo(PAGE);

    assertThat(setup.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(setup.show().getNeedsRecoveryKey()).isFalse();
    assertThat(useRecoveryKey(browser(), "alice", key).location()).endsWith(PAGE);
  }

  @Test
  void aCancelledKeyIsForgotten() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.startRecoveryKey();
    String key = setup.showRecoveryKey().getRecoveryKey();

    assertThat(setup.cancelRecoveryKey()).isEqualTo(PAGE);

    assertThat(setup.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(setup.showRecoveryKey().getRecoveryKey()).isEmpty();
    assertThat(setup.askForRecoveryKey()).isEqualTo(PAGE);
    assertThat(setup.confirmRecoveryKey(key)).isEqualTo(PAGE);
    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void aKeyIsMadeOnlyWhenOneIsNeeded() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);

    var refused = refused(setup::startRecoveryKey);

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo("You already have a recovery key.");
    assertThat(setup.showRecoveryKey().getLocation()).isEqualTo(PAGE);
  }

  @Test
  void aSavedKeyIsNotReplacedInTheSameSetup() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.saveRecoveryKey();
    var saved = stored(alice).recoveryKey();

    assertThat(refused(setup::startRecoveryKey).text())
        .isEqualTo("You already have a recovery key.");

    assertThat(stored(alice).recoveryKey()).isEqualTo(saved);
  }

  @Test
  void aKeyThatWasSavedMeanwhileIsKept() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.startRecoveryKey();
    String key = setup.showRecoveryKey().getRecoveryKey();
    given.recoveryKey(alice);
    var saved = stored(alice).recoveryKey();

    assertThat(setup.confirmRecoveryKey(key)).isEqualTo(PAGE);

    assertThat(stored(alice).recoveryKey()).isEqualTo(saved);
  }

  @Test
  void aKeyOfTheSecurityPageIsNotSavedHere() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var browser = signIn(alice);
    var page = new SecurityPage(browser);
    page.startRecoveryKey();
    String key = page.showRecoveryKey().getRecoveryKey();
    assertThat(useRecoveryKey(browser, "alice", Given.RECOVERY_KEY).location()).endsWith(PAGE);
    var setup = new SetupPage(browser);
    var before = stored(alice);

    assertThat(setup.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(setup.askForRecoveryKey()).isEqualTo(PAGE);
    assertThat(setup.confirmRecoveryKey(key)).isEqualTo(PAGE);

    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void theUsedKeyWorksUntilTheNewOneIsSaved() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    setUpWithRecoveryKey(alice).startRecoveryKey();
    var setup = setUpWithRecoveryKey(alice);

    String key = setup.saveRecoveryKey();

    assertThat(useRecoveryKey(browser(), "alice", Given.RECOVERY_KEY).location())
        .endsWith("?error");
    assertThat(useRecoveryKey(browser(), "alice", key).location()).endsWith(PAGE);
  }

  @Test
  void theNewKeyStaysWhenThePasswordIsSet() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var setup = setUpWithRecoveryKey(alice);
    setup.saveRecoveryKey();
    var key = stored(alice).recoveryKey();

    setup.setPassword();

    assertThat(stored(alice).recoveryKey()).isEqualTo(key);
    assertThat(stored(alice).password()).isNotNull();
  }

  @Test
  void aNewKeyIsNewAlsoWhenTheClockOfTheDatabaseWentBack() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var setup = setUpWithRecoveryKey(alice);
    setup.saveRecoveryKey();
    var key = stored(alice).recoveryKey();
    db.update("UPDATE g_user_recovery_key SET created_at=now()-INTERVAL '1 day'");

    assertThat(setup.show().getNeedsRecoveryKey()).isFalse();
    setup.setPassword();

    assertThat(stored(alice).recoveryKey()).isEqualTo(key);
  }

  @Test
  void theUsedKeyIsRetiredWhenThePasswordIsSet() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var setup = setUpWithRecoveryKey(alice);
    assertThat(stored(alice).recoveryKey()).isNotNull();

    setup.setPassword();

    assertThat(stored(alice).recoveryKey()).isNull();
    assertThat(setup.show().getDone()).isTrue();
  }

  @Test
  void aMailedLinkLeavesTheSavedKeyAlone() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var setup = setUpWithEmail(alice);

    setup.setPassword();

    assertThat(useRecoveryKey(browser(), "alice", Given.RECOVERY_KEY).location()).endsWith(PAGE);
  }
}
