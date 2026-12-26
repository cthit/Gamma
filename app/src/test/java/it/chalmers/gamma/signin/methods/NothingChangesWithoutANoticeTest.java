package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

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

    whileMailCannotBeQueued(() -> {
      var refused = refused(() -> new SecurityPage(browser).removePasskey(passkey));
      assertThat(refused.code()).isEqualTo("internal");
    });

    assertThat(stored(alice)).isEqualTo(before);
    assertThat(hasGrant(alice)).isTrue();
    assertThat(isSignedIn(browser)).isTrue();
  }

  @Test
  void aPasskeyIsNotAdded() {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
    var browser = signIn(alice);
    var before = stored(alice);

    whileMailCannotBeQueued(
        () -> assertThat(new PasskeyDevice().register(browser, "Laptop").status()).isEqualTo(500));

    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void anAppAndItsRecoveryKeyAreNotSaved() {
    var alice = given.member("alice");
    var page = securityPage(alice);
    page.confirmApp(totp(page.newAppSecret()));
    String key = page.showRecoveryKey().getRecoveryKey();
    var before = stored(alice);

    whileMailCannotBeQueued(() -> refused(() -> page.confirmRecoveryKey(key)));

    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void aRecoveryKeyIsNotUsed() {
    var alice = given.member("alice");
    given.passkey(alice);
    givenRecoveryKey(alice);
    var browser = signIn(alice);
    var before = stored(alice);

    whileMailCannotBeQueued(
        () -> assertThat(useRecoveryKey(browser(), "alice", KEY).status()).isEqualTo(500));

    assertThat(stored(alice)).isEqualTo(before);
    assertThat(isSignedIn(browser)).isTrue();
  }

  @Test
  void aPasswordIsNotSetAndTheUsedRecoveryKeyIsKept() {
    var alice = given.member("alice");
    givenRecoveryKey(alice);
    var setup = setUpWithRecoveryKey(alice);
    var before = stored(alice);

    whileMailCannotBeQueued(() -> refused(setup::setPassword));

    assertThat(stored(alice)).isEqualTo(before);
    setup.setPassword();
    assertThat(stored(alice).password()).isNotNull();
  }
}
