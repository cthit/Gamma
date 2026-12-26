package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.PasskeyDevice;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Every change waits for the one before it, and then looks again at what is allowed. */
class SimultaneousChangesTest extends SignInMethodsFixture {

  private static final String PASSWORD = "a brand new password";
  private static final String UNAVAILABLE_APP = "/me/security?error=totp-unavailable";
  private static final String UNAVAILABLE_KEY = "/me/security?error=recovery-key-unavailable";

  @Test
  void ofTwoPasskeysRemovedAtOnceOneStays() {
    var alice = passwordless("alice");
    String one = given.passkey(alice).credentialId();
    String two = given.passkey(alice).credentialId();
    var page = securityPage(alice);

    String location =
        hold(alice)
            .during(
                () -> page.removePasskey(one),
                other -> other.update("DELETE FROM user_credentials WHERE credential_id=?", two));

    assertThat(location).isEqualTo("/me/security/passkeys/replace-with-password");
    assertThat(stored(alice).passkeys()).containsExactly(one);
  }

  @Test
  void aPasswordRemovedMeanwhileMakesThePasskeyTheLastWayToSignIn() {
    var alice = given.member("alice");
    String passkey = given.passkey(alice).credentialId();
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));

    String location =
        hold(alice)
            .during(
                () -> page.removePasskey(passkey),
                other -> other.update("UPDATE g_user SET password=NULL"));

    assertThat(location).isEqualTo("/me/security/passkeys/replace-with-password");
    assertThat(stored(alice).passkeys()).containsExactly(passkey);
  }

  @Test
  void aPasskeyRemovedMeanwhileKeepsThePassword() {
    var alice = given.member("alice");
    given.passkey(alice);
    var page = securityPage(alice);

    String location =
        hold(alice)
            .during(page::removePassword, other -> other.update("DELETE FROM user_credentials"));

    assertThat(location).isEqualTo("/me/security?error=no-passkey");
    assertThat(stored(alice).password()).isNotNull();
  }

  @Test
  void twoAdminsCannotBothRemoveTheirLastPasskey() {
    var alice = given.admin("alice");
    var bruno = given.admin("bruno");
    var pageOfAlice = securityPage(alice);
    var pageOfBruno = securityPage(bruno);
    String passkeyOfAlice = stored(alice).passkeys().getFirst();
    String passkeyOfBruno = stored(bruno).passkeys().getFirst();

    var calls =
        hold("SELECT pg_advisory_xact_lock(7102463)")
            .inOrder(
                () -> refused(() -> pageOfAlice.removePasskey(passkeyOfAlice)),
                () -> refused(() -> pageOfBruno.removePasskey(passkeyOfBruno)));

    assertThat(calls)
        .extracting(call -> call.answer().code())
        .containsExactly("unauthenticated", "failed_precondition");

    assertThat(stored(alice).passkeys().size() + stored(bruno).passkeys().size()).isOne();
  }

  @Test
  void anAdminLockedMeanwhileLeavesTheOtherWithTheirPasskey() {
    var alice = given.admin("alice");
    var bruno = given.admin("bruno");
    var page = securityPage(alice);
    String passkey = stored(alice).passkeys().getFirst();

    var call =
        hold("SELECT pg_advisory_xact_lock(7102463)")
            .during(
                () -> refused(() -> page.removePasskey(passkey)),
                other ->
                    other.update("UPDATE g_user SET locked=true WHERE user_id=?", bruno.uuid()));

    assertThat(call.code()).isEqualTo("failed_precondition");

    assertThat(stored(alice).passkeys()).containsExactly(passkey);
  }

  /** Otherwise an admin who locks the account at the same time could wait for it forever. */
  @Test
  void removingAPasskeyDoesNotHoldTheAccountWhileItWaitsForOtherAdminChanges() {
    var alice = passwordless("alice");
    String passkey = given.passkey(alice).credentialId();
    var before = stored(alice).passkeys();
    var removing = securityPage(alice);
    var replacing = securityPage(alice);

    try (var lock = hold("SELECT pg_advisory_xact_lock(7102463)")) {
      var removal = lock.next(() -> refused(() -> removing.removePasskey(passkey)));
      var replacement =
          lock.next(() -> refused(() -> replacing.replaceLastPasskey(passkey, PASSWORD)));
      lock.db().update("UPDATE g_user SET locked=true,sessions_revoked_at=now()");
      lock.commit();

      assertThat(removal.answer().code()).isEqualTo("permission_denied");
      assertThat(replacement.answer().code()).isEqualTo("permission_denied");
    }

    assertThat(stored(alice).passkeys()).isEqualTo(before);
  }

  @Test
  void aPasskeyThatIsNoLongerTheLastIsNotReplacedWithAPassword() {
    var alice = passwordless("alice");
    String passkey = given.passkey(alice).credentialId();
    var page = securityPage(alice);

    String location =
        hold(alice)
            .during(
                () -> page.replaceLastPasskey(passkey, PASSWORD),
                other ->
                    other.update(
                        """
                        INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,backup_eligible,backup_state,label)
                        SELECT 'another',id,'',false,false,'Laptop' FROM user_entities
                        """));

    assertThat(location).isEqualTo("/me/security");
    assertThat(stored(alice).password()).isNull();
    assertThat(stored(alice).passkeys()).hasSize(2);
  }

  @Test
  void aNewAdminGetsNoPasswordInsteadOfThePasskey() {
    var alice = passwordless("alice");
    String passkey = given.passkey(alice).credentialId();
    var page = securityPage(alice);

    String location =
        hold(alice).during(() -> page.replaceLastPasskey(passkey, PASSWORD), makeAdmin(alice));

    assertThat(location).isEqualTo("/me/security");
    assertThat(stored(alice).password()).isNull();
    assertThat(stored(alice).passkeys()).containsExactly(passkey);
  }

  @Test
  void anAppIsNotEnabledForSomeoneWhoLostTheirPassword() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.recoveryKey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    String secret = page.newAppSecret();

    String location =
        hold(alice)
            .during(
                () -> page.confirmApp(totp(secret)),
                other -> other.update("UPDATE g_user SET password=NULL"));

    assertThat(location).isEqualTo(UNAVAILABLE_APP);
    assertThat(stored(alice).app()).isNull();
  }

  @Test
  void anAppIsNotEnabledForANewAdmin() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.recoveryKey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    String secret = page.newAppSecret();

    String location = hold(alice).during(() -> page.confirmApp(totp(secret)), makeAdmin(alice));

    assertThat(location).isEqualTo(UNAVAILABLE_APP);
    assertThat(stored(alice).app()).isNull();
    assertThat(page.showApp().getLocation()).isEqualTo("/me/security");
  }

  @Test
  void anAppNeedsANewRecoveryKeyWhenTheOldOneWasRemovedMeanwhile() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var page = securityPage(alice);
    String secret = page.newAppSecret();

    String location =
        hold(alice)
            .during(
                () -> page.confirmApp(totp(secret)),
                other -> other.update("DELETE FROM g_user_recovery_key"));

    assertThat(location).isEqualTo("/me/security/recovery-key");
    assertThat(stored(alice).app()).isNull();
    assertThat(page.confirmRecoveryKey(page.showRecoveryKey().getRecoveryKey()))
        .isEqualTo("/me/security?done=totp-enabled");
  }

  @Test
  void aRecoveryKeyIsNotSavedForANewAdmin() {
    var alice = given.member("alice");
    given.passkey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    page.startRecoveryKey();
    String key = page.showRecoveryKey().getRecoveryKey();

    assertThat(hold(alice).during(() -> page.confirmRecoveryKey(key), makeAdmin(alice)))
        .isEqualTo(UNAVAILABLE_KEY);

    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void emailRecoveryStaysOnForANewAdmin() {
    var alice = given.member("alice");
    given.passkey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    page.turnOffEmailRecovery();
    String key = page.showRecoveryKey().getRecoveryKey();

    assertThat(hold(alice).during(() -> page.confirmRecoveryKey(key), makeAdmin(alice)))
        .isEqualTo(UNAVAILABLE_KEY);

    assertThat(stored(alice).recoveryKey()).isNull();
    assertThat(stored(alice).emailRecovery()).isTrue();
  }

  @Test
  void emailRecoveryIsNotTurnedOnForAnAddressThatAnAdminJustChanged() {
    var alice = given.member("alice");
    givenEmailRecoveryOff(alice);
    var page = securityPage(alice);

    String location =
        hold(alice)
            .during(
                page::turnOnEmailRecovery,
                other ->
                    other.update("UPDATE g_user SET email_recovery_requires_verification=true"));

    assertThat(location).isEqualTo("/me/security?error=recovery-email-unverified");
    assertThat(stored(alice).emailRecovery()).isFalse();
  }

  @Test
  void nothingIsChangedFromASessionThatEndedMeanwhile() {
    var alice = given.member("alice");
    String passkey = given.passkey(alice).credentialId();
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    var before = stored(alice);

    assertRefusedWhenSessionsEnd(alice, page -> page.removePasskey(passkey));
    assertRefusedWhenSessionsEnd(alice, SecurityPage::removePassword);
    assertRefusedWhenSessionsEnd(alice, SecurityPage::removeApp);
    assertRefusedWhenSessionsEnd(alice, SecurityPage::turnOnEmailRecovery);
    assertRefusedWhenSessionsEnd(alice, page -> page.replaceLastPasskey(passkey, PASSWORD));

    var after = stored(alice);
    assertThat(after.generation()).isEqualTo(before.generation() + 5);
    assertThat(after).usingRecursiveComparison().ignoringFields("generation").isEqualTo(before);
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  void aSecretConfirmedInASessionThatEndedMeanwhileIsNotSaved() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var before = stored(alice).recoveryKey();
    var app = securityPage(alice);
    String secret = app.newAppSecret();
    assertDeniedAfterWaiting(alice, () -> app.confirmApp(totp(secret)));

    var key = securityPage(alice);
    key.startRecoveryKey();
    String typed = key.showRecoveryKey().getRecoveryKey();
    assertDeniedAfterWaiting(alice, () -> key.confirmRecoveryKey(typed));

    assertThat(stored(alice).app()).isNull();
    assertThat(stored(alice).recoveryKey()).isEqualTo(before);
  }

  @Test
  void aPasskeyIsNotAddedFromASessionThatEndedMeanwhile() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    String registration = registration(browser);

    var call =
        hold(alice)
            .during(
                () -> browser.postJson("/webauthn/register", registration),
                other -> other.update("UPDATE g_user SET sessions_revoked_at=now()"));

    assertThat(call.status()).isEqualTo(500);

    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(stored(alice).password()).isNotNull();
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  void anAccountThatIsDeletedMeanwhileIsNotFound() {
    var alice = given.member("alice");
    var page = securityPage(alice);

    var refused =
        hold(alice)
            .during(() -> refused(page::removeApp), other -> other.update("DELETE FROM g_user"));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The user was not found.");
  }

  private static Consumer<JdbcTemplate> makeAdmin(Person person) {
    return other -> new Given(other).adminRights(person);
  }

  private void assertRefusedWhenSessionsEnd(Person person, Consumer<SecurityPage> click) {
    var page = new SecurityPage(signIn(person, Duration.ZERO, Factor.PASSKEY));
    assertDeniedAfterWaiting(person, () -> click.accept(page));
  }

  private void assertDeniedAfterWaiting(Person person, Runnable call) {
    var running =
        hold(person)
            .during(
                () -> refused(call),
                other -> other.update("UPDATE g_user SET sessions_revoked_at=now()"));

    assertThat(running.code()).isEqualTo("permission_denied");
  }

  private static String registration(Browser browser) {
    return new PasskeyDevice()
        .registration(browser.postJson("/webauthn/register/options", "").body(), "Laptop");
  }
}
