package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.HeldLock;
import it.chalmers.gamma.testing.PasskeyDevice;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Every change waits for the one before it, and then looks again at what is allowed. */
class SimultaneousChangesTest extends SignInMethodsFixture {

  private static final String PASSWORD = "a brand new password";
  private static final String UNAVAILABLE_APP = "/me/security?error=totp-unavailable";
  private static final String UNAVAILABLE_KEY = "/me/security?error=recovery-key-unavailable";

  @Test
  void ofTwoPasskeysRemovedAtOnceOneStays() throws Exception {
    var alice = passwordless("alice");
    String one = given.passkey(alice).credentialId();
    String two = given.passkey(alice).credentialId();
    var page = securityPage(alice);

    String location =
        whileWaiting(
            alice,
            () -> page.removePasskey(one),
            lock -> lock.db().update("DELETE FROM user_credentials WHERE credential_id=?", two));

    assertThat(location).isEqualTo("/me/security/passkeys/replace-with-password");
    assertThat(stored(alice).passkeys()).containsExactly(one);
  }

  @Test
  void aPasswordRemovedMeanwhileMakesThePasskeyTheLastWayToSignIn() throws Exception {
    var alice = given.member("alice");
    String passkey = given.passkey(alice).credentialId();
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));

    String location =
        whileWaiting(
            alice,
            () -> page.removePasskey(passkey),
            lock -> lock.db().update("UPDATE g_user SET password=NULL"));

    assertThat(location).isEqualTo("/me/security/passkeys/replace-with-password");
    assertThat(stored(alice).passkeys()).containsExactly(passkey);
  }

  @Test
  void aPasskeyRemovedMeanwhileKeepsThePassword() throws Exception {
    var alice = given.member("alice");
    given.passkey(alice);
    var page = securityPage(alice);

    String location =
        whileWaiting(
            alice, page::removePassword, lock -> lock.db().update("DELETE FROM user_credentials"));

    assertThat(location).isEqualTo("/me/security?error=no-passkey");
    assertThat(stored(alice).password()).isNotNull();
  }

  @Test
  void twoAdminsCannotBothRemoveTheirLastPasskey() throws Exception {
    var alice = given.admin("alice");
    var bruno = given.admin("bruno");
    var pageOfAlice = securityPage(alice);
    var pageOfBruno = securityPage(bruno);
    String passkeyOfAlice = stored(alice).passkeys().getFirst();
    String passkeyOfBruno = stored(bruno).passkeys().getFirst();

    try (var lock = hold("SELECT pg_advisory_xact_lock(7102463)")) {
      var first = inBackground(() -> refused(() -> pageOfAlice.removePasskey(passkeyOfAlice)));
      var second = inBackground(() -> refused(() -> pageOfBruno.removePasskey(passkeyOfBruno)));
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(Stream.of(first.answer(), second.answer()).map(Refused::code))
          .containsExactlyInAnyOrder("unauthenticated", "failed_precondition");
    }

    assertThat(stored(alice).passkeys().size() + stored(bruno).passkeys().size()).isOne();
  }

  @Test
  void anAdminLockedMeanwhileLeavesTheOtherWithTheirPasskey() throws Exception {
    var alice = given.admin("alice");
    var bruno = given.admin("bruno");
    var page = securityPage(alice);
    String passkey = stored(alice).passkeys().getFirst();

    try (var lock = hold("SELECT pg_advisory_xact_lock(7102463)")) {
      var call = inBackground(() -> refused(() -> page.removePasskey(passkey)));
      lock.awaitWaiter();
      lock.db().update("UPDATE g_user SET locked=true WHERE user_id=?", bruno.uuid());
      lock.commit();

      assertThat(call.answer().code()).isEqualTo("failed_precondition");
    }

    assertThat(stored(alice).passkeys()).containsExactly(passkey);
  }

  /** Otherwise an admin who locks the account at the same time could wait for it forever. */
  @Test
  void removingAPasskeyDoesNotHoldTheAccountWhileItWaitsForOtherAdminChanges() throws Exception {
    var alice = passwordless("alice");
    String passkey = given.passkey(alice).credentialId();
    var before = stored(alice).passkeys();
    var removing = securityPage(alice);
    var replacing = securityPage(alice);

    try (var lock = hold("SELECT pg_advisory_xact_lock(7102463)")) {
      var removal = inBackground(() -> refused(() -> removing.removePasskey(passkey)));
      var replacement =
          inBackground(() -> refused(() -> replacing.replaceLastPasskey(passkey, PASSWORD)));
      lock.awaitWaiters(2);
      lock.db().update("UPDATE g_user SET locked=true,sessions_revoked_at=now()");
      lock.commit();

      assertThat(removal.answer().code()).isEqualTo("permission_denied");
      assertThat(replacement.answer().code()).isEqualTo("permission_denied");
    }

    assertThat(stored(alice).passkeys()).isEqualTo(before);
  }

  @Test
  void aPasskeyThatIsNoLongerTheLastIsNotReplacedWithAPassword() throws Exception {
    var alice = passwordless("alice");
    String passkey = given.passkey(alice).credentialId();
    var page = securityPage(alice);

    String location =
        whileWaiting(
            alice,
            () -> page.replaceLastPasskey(passkey, PASSWORD),
            lock ->
                lock.db()
                    .update(
                        """
                        INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,backup_eligible,backup_state,label)
                        SELECT 'another',id,'',false,false,'Laptop' FROM user_entities
                        """));

    assertThat(location).isEqualTo("/me/security");
    assertThat(stored(alice).password()).isNull();
    assertThat(stored(alice).passkeys()).hasSize(2);
  }

  @Test
  void aNewAdminGetsNoPasswordInsteadOfThePasskey() throws Exception {
    var alice = passwordless("alice");
    String passkey = given.passkey(alice).credentialId();
    var page = securityPage(alice);

    String location =
        whileWaiting(alice, () -> page.replaceLastPasskey(passkey, PASSWORD), makeAdmin(alice));

    assertThat(location).isEqualTo("/me/security");
    assertThat(stored(alice).password()).isNull();
    assertThat(stored(alice).passkeys()).containsExactly(passkey);
  }

  @Test
  void anAppIsNotEnabledForSomeoneWhoLostTheirPassword() throws Exception {
    var alice = given.member("alice");
    given.passkey(alice);
    givenRecoveryKey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    String secret = page.newAppSecret();

    String location =
        whileWaiting(
            alice,
            () -> page.confirmApp(totp(secret)),
            lock -> lock.db().update("UPDATE g_user SET password=NULL"));

    assertThat(location).isEqualTo(UNAVAILABLE_APP);
    assertThat(stored(alice).app()).isNull();
  }

  @Test
  void anAppIsNotEnabledForANewAdmin() throws Exception {
    var alice = given.member("alice");
    given.passkey(alice);
    givenRecoveryKey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    String secret = page.newAppSecret();

    String location = whileWaiting(alice, () -> page.confirmApp(totp(secret)), makeAdmin(alice));

    assertThat(location).isEqualTo(UNAVAILABLE_APP);
    assertThat(stored(alice).app()).isNull();
    assertThat(page.showApp().getLocation()).isEqualTo("/me/security");
  }

  @Test
  void anAppNeedsANewRecoveryKeyWhenTheOldOneWasRemovedMeanwhile() throws Exception {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
    var page = securityPage(alice);
    String secret = page.newAppSecret();

    String location =
        whileWaiting(
            alice,
            () -> page.confirmApp(totp(secret)),
            lock -> lock.db().update("DELETE FROM g_user_recovery_key"));

    assertThat(location).isEqualTo("/me/security/recovery-key");
    assertThat(stored(alice).app()).isNull();
    assertThat(page.confirmRecoveryKey(page.showRecoveryKey().getRecoveryKey()))
        .isEqualTo("/me/security?done=totp-enabled");
  }

  @Test
  void aRecoveryKeyIsNotSavedForANewAdmin() throws Exception {
    var alice = given.member("alice");
    given.passkey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    page.startRecoveryKey();
    String key = page.showRecoveryKey().getRecoveryKey();

    assertThat(whileWaiting(alice, () -> page.confirmRecoveryKey(key), makeAdmin(alice)))
        .isEqualTo(UNAVAILABLE_KEY);

    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void emailRecoveryStaysOnForANewAdmin() throws Exception {
    var alice = given.member("alice");
    given.passkey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    page.turnOffEmailRecovery();
    String key = page.showRecoveryKey().getRecoveryKey();

    assertThat(whileWaiting(alice, () -> page.confirmRecoveryKey(key), makeAdmin(alice)))
        .isEqualTo(UNAVAILABLE_KEY);

    assertThat(stored(alice).recoveryKey()).isNull();
    assertThat(stored(alice).emailRecovery()).isTrue();
  }

  @Test
  void emailRecoveryIsNotTurnedOnForAnAddressThatAnAdminJustChanged() throws Exception {
    var alice = given.member("alice");
    givenEmailRecoveryOff(alice);
    var page = securityPage(alice);

    String location =
        whileWaiting(
            alice,
            page::turnOnEmailRecovery,
            lock ->
                lock.db().update("UPDATE g_user SET email_recovery_requires_verification=true"));

    assertThat(location).isEqualTo("/me/security?error=recovery-email-unverified");
    assertThat(stored(alice).emailRecovery()).isFalse();
  }

  @Test
  void nothingIsChangedFromASessionThatEndedMeanwhile() throws Exception {
    var alice = given.member("alice");
    String passkey = given.passkey(alice).credentialId();
    givenApp(alice);
    givenRecoveryKey(alice);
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
  void aSecretConfirmedInASessionThatEndedMeanwhileIsNotSaved() throws Exception {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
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
  void aPasskeyIsNotAddedFromASessionThatEndedMeanwhile() throws Exception {
    var alice = given.member("alice");
    var browser = signIn(alice);
    String registration = registration(browser);

    try (var lock = lock(alice)) {
      var call = inBackground(() -> browser.postJson("/webauthn/register", registration));
      lock.awaitWaiter();
      lock.db().update("UPDATE g_user SET sessions_revoked_at=now()");
      lock.commit();

      assertThat(call.answer().status()).isEqualTo(500);
    }

    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(stored(alice).password()).isNotNull();
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  void anAccountThatIsDeletedMeanwhileIsNotFound() throws Exception {
    var alice = given.member("alice");
    var page = securityPage(alice);

    try (var lock = lock(alice)) {
      var call = inBackground(() -> refused(page::removeApp));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_user");
      lock.commit();

      assertThat(call.answer().code()).isEqualTo("not_found");
      assertThat(call.answer().text()).isEqualTo("The user was not found.");
    }
  }

  private interface Change {
    void make(HeldLock lock);
  }

  private interface Click {
    void on(SecurityPage page);
  }

  private static Change makeAdmin(Person person) {
    return lock ->
        lock.db()
            .update("INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now())", person.uuid());
  }

  private HeldLock lock(Person person) {
    return hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", person.uuid());
  }

  /** Makes the change after the call was let in, but before it has the account to itself. */
  private String whileWaiting(Person person, Callable<String> call, Change change)
      throws Exception {
    try (var lock = lock(person)) {
      var running = inBackground(call);
      lock.awaitWaiter();
      change.make(lock);
      lock.commit();
      return running.answer();
    }
  }

  private void assertRefusedWhenSessionsEnd(Person person, Click click) throws Exception {
    var page = new SecurityPage(signIn(person, Duration.ZERO, Factor.PASSKEY));
    assertDeniedAfterWaiting(person, () -> click.on(page));
  }

  private void assertDeniedAfterWaiting(Person person, Runnable call) throws Exception {
    try (var lock = lock(person)) {
      var running = inBackground(() -> refused(call));
      lock.awaitWaiter();
      lock.db().update("UPDATE g_user SET sessions_revoked_at=now()");
      lock.commit();

      assertThat(running.answer().code()).isEqualTo("permission_denied");
    }
  }

  private static String registration(Browser browser) {
    return new PasskeyDevice()
        .registration(browser.postJson("/webauthn/register/options", "").body(), "Laptop");
  }
}
