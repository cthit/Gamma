package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.HeldLock;
import it.chalmers.gamma.testing.PasskeyDevice;
import it.chalmers.gamma.testing.Person;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** A step of a setup waits for other changes of the account, and then looks again. */
class ChangesDuringSetupTest extends SignInMethodsFixture {

  private static final Consumer<HeldLock> END_SESSIONS =
      lock -> lock.db().update("UPDATE g_user SET sessions_revoked_at=now()");

  @Test
  void aSecondPasswordSentAtOnceIsRefused() throws Exception {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);

    var refused =
        whileWaiting(
            alice,
            () -> refused(setup::setPassword),
            lock -> lock.db().update("UPDATE g_user SET password='{bcrypt}$first'"));

    assertThat(refused.text())
        .isEqualTo("You have already set up how you sign in. Continue to signing in.");
    assertThat(stored(alice).password()).isEqualTo("{bcrypt}$first");
  }

  @Test
  void aPasswordIsNotSetOnceTheRequiredKeyIsGone() throws Exception {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.saveRecoveryKey();

    var refused =
        whileWaiting(
            alice,
            () -> refused(setup::setPassword),
            lock -> lock.db().update("DELETE FROM g_user_recovery_key"));

    assertThat(refused.text()).isEqualTo("Save a new recovery key first.");
    assertThat(stored(alice).password()).isNull();
  }

  @Test
  void aSetupThatWasReplacedMeanwhileSetsNoPassword() throws Exception {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);

    var refused = whileWaiting(alice, () -> refused(setup::setPassword), END_SESSIONS);

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(stored(alice).password()).isNull();
  }

  @Test
  void aSetupThatWasReplacedMeanwhileSavesNoKey() throws Exception {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.startRecoveryKey();
    String key = setup.showRecoveryKey().getRecoveryKey();

    var refused =
        whileWaiting(alice, () -> refused(() -> setup.confirmRecoveryKey(key)), END_SESSIONS);

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void ofAPasskeyAndAPasswordSentAtOnceTheFirstWins() throws Exception {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    String registration = registration(setup);

    var answer =
        whileWaiting(
            alice,
            () -> setup.browser().postJson("/webauthn/register", registration),
            lock -> lock.db().update("UPDATE g_user SET password='{bcrypt}$first'"));

    assertThat(answer.status()).isEqualTo(500);
    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(stored(alice).password()).isEqualTo("{bcrypt}$first");
  }

  @Test
  void aSetupThatWasReplacedMeanwhileAddsNoPasskey() throws Exception {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    String registration = registration(setup);

    var answer =
        whileWaiting(
            alice,
            () -> setup.browser().postJson("/webauthn/register", registration),
            END_SESSIONS);

    assertThat(answer.status()).isEqualTo(500);
    assertThat(stored(alice).passkeys()).isEmpty();
  }

  private static String registration(SetupPage setup) {
    var options = setup.browser().postJson("/webauthn/register/options", "");
    return new PasskeyDevice().registration(options.body(), "Phone");
  }

  private <T> T whileWaiting(Person person, Callable<T> call, Consumer<HeldLock> change)
      throws Exception {
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", person.uuid())) {
      var running = inBackground(call);
      lock.awaitWaiter();
      change.accept(lock);
      lock.commit();
      return running.answer();
    }
  }
}
