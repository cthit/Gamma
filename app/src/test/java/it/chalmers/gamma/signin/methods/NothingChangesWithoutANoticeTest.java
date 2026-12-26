package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.PasskeyDevice;
import org.junit.jupiter.api.Test;

/** A change and the mail about it are saved together, so nothing changes without a notice. */
class NothingChangesWithoutANoticeTest extends SignInMethodsFixture {

  @Test
  void aPasskeyIsNotRemoved() {
    var alice = given.member("alice");
    String passkey = given.passkey(alice).credentialId();
    givenGrant(alice);
    var browser = signIn(alice);
    var before = stored(alice);

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      var refused = refused(() -> new SecurityPage(browser).removePasskey(passkey));
      assertThat(refused.code()).isEqualTo("internal");
    }

    assertThat(stored(alice)).isEqualTo(before);
    assertThat(hasGrant(alice)).isTrue();
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void aPasskeyIsNotAdded() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var browser = signIn(alice);
    var before = stored(alice);

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      assertThat(new PasskeyDevice().register(browser, "Laptop").status()).isEqualTo(500);
    }

    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void anAppAndItsRecoveryKeyAreNotSaved() {
    var alice = given.member("alice");
    var page = securityPage(alice);
    page.confirmApp(totp(page.newAppSecret()));
    String key = page.showRecoveryKey().getRecoveryKey();
    var before = stored(alice);

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      refused(() -> page.confirmRecoveryKey(key));
    }

    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void aRecoveryKeyIsNotUsed() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.recoveryKey(alice);
    var browser = signIn(alice);
    var before = stored(alice);

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      assertThat(useRecoveryKey(browser(), "alice", Given.RECOVERY_KEY).status()).isEqualTo(500);
    }

    assertThat(stored(alice)).isEqualTo(before);
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void aPasswordIsNotSetAndTheUsedRecoveryKeyIsKept() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var setup = setUpWithRecoveryKey(alice);
    var before = stored(alice);

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      refused(setup::setPassword);
    }

    assertThat(stored(alice)).isEqualTo(before);
    setup.setPassword();
    assertThat(stored(alice).password()).isNotNull();
  }
}
