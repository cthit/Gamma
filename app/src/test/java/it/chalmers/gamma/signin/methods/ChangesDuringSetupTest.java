package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.PasskeyDevice;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** A step of a setup waits for other changes of the account, and then looks again. */
class ChangesDuringSetupTest extends SignInMethodsFixture {

  private static final Consumer<JdbcTemplate> END_SESSIONS =
      other -> other.update("UPDATE g_user SET sessions_revoked_at=now()");

  @Test
  void aSecondPasswordSentAtOnceIsRefused() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);

    var refused =
        hold(alice)
            .during(
                () -> refused(setup::setPassword),
                other -> other.update("UPDATE g_user SET password='{bcrypt}$first'"));

    assertThat(refused.text())
        .isEqualTo("You have already set up how you sign in. Continue to signing in.");
    assertThat(stored(alice).password()).isEqualTo("{bcrypt}$first");
  }

  @Test
  void aPasswordIsNotSetOnceTheRequiredKeyIsGone() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.saveRecoveryKey();

    var refused =
        hold(alice)
            .during(
                () -> refused(setup::setPassword),
                other -> other.update("DELETE FROM g_user_recovery_key"));

    assertThat(refused.text()).isEqualTo("Save a new recovery key first.");
    assertThat(stored(alice).password()).isNull();
  }

  @Test
  void aSetupThatWasReplacedMeanwhileSetsNoPassword() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);

    var refused = hold(alice).during(() -> refused(setup::setPassword), END_SESSIONS);

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(stored(alice).password()).isNull();
  }

  @Test
  void aSetupThatWasReplacedMeanwhileSavesNoKey() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.startRecoveryKey();
    String key = setup.showRecoveryKey().getRecoveryKey();

    var refused =
        hold(alice).during(() -> refused(() -> setup.confirmRecoveryKey(key)), END_SESSIONS);

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void aMailedLinkDoesNotReplaceAnAppThatWasTurnedOnMeanwhile() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    var before = stored(alice);

    assertThat(setup.show().getCanAddPasskey()).isFalse();
    assertThat(new PasskeyDevice().register(setup.browser(), "Phone").location())
        .endsWith("/sign-in-setup");

    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void aMailedLinkDoesNotMakeARecoveryKeyForAnAppThatWasTurnedOnMeanwhile() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    given.authenticatorApp(alice);
    var before = stored(alice);

    var refused = refused(setup::setPassword);
    setup.saveRecoveryKey();

    assertThat(refused.text()).isEqualTo("Save a new recovery key first.");
    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void ofAPasskeyAndAPasswordSentAtOnceTheFirstWins() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    String registration = registration(setup);

    var answer =
        hold(alice)
            .during(
                () -> setup.browser().postJson("/webauthn/register", registration),
                other -> other.update("UPDATE g_user SET password='{bcrypt}$first'"));

    assertThat(answer.status()).isEqualTo(500);
    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(stored(alice).password()).isEqualTo("{bcrypt}$first");
  }

  @Test
  void aSetupThatWasReplacedMeanwhileAddsNoPasskey() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    String registration = registration(setup);

    var answer =
        hold(alice)
            .during(
                () -> setup.browser().postJson("/webauthn/register", registration), END_SESSIONS);

    assertThat(answer.status()).isEqualTo(500);
    assertThat(stored(alice).passkeys()).isEmpty();
  }

  private static String registration(SetupPage setup) {
    var options = setup.browser().postJson("/webauthn/register/options", "");
    return new PasskeyDevice().registration(options.body(), "Phone");
  }
}
