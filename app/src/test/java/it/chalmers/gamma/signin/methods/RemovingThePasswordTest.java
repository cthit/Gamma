package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Given;
import org.junit.jupiter.api.Test;

class RemovingThePasswordTest extends SignInMethodsFixture {

  @Test
  void withoutAPasskeyThePasswordStays() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var before = stored(alice);

    assertThat(new SecurityPage(browser).removePassword())
        .isEqualTo("/me/security?error=no-passkey");

    assertThat(browser.isSignedIn()).isTrue();
    assertThat(stored(alice)).isEqualTo(before);
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  void theAppAndTheRecoveryKeyGoWithThePassword() {
    var alice = given.member("alice");
    var passkey = given.passkey(alice);
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    var browser = signIn(alice);

    assertSignedOut(refused(() -> new SecurityPage(browser).removePassword()), browser);

    var after = stored(alice);
    assertThat(after.password()).isNull();
    assertThat(after.app()).isNull();
    assertThat(after.recoveryKey()).isNull();
    assertThat(after.passkeys()).containsExactly(passkey.credentialId());
    assertThat(notices(alice)).containsExactly("Your password was removed.");
    assertThat(browser().enterPassword(alice.cid(), Given.PASSWORD).location())
        .endsWith("/login?error");
  }

  @Test
  void theRecoveryKeyStaysWhenItIsTheOnlyWayBack() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var key = stored(alice).recoveryKey();

    refused(() -> securityPage(alice).removePassword());

    assertThat(stored(alice).recoveryKey()).isEqualTo(key);
  }

  @Test
  void removingAPasswordThatIsNotThereAlsoSignsOutAndSendsANotice() {
    var alice = passwordless("alice");
    given.passkey(alice);
    var browser = signIn(alice);

    assertSignedOut(refused(() -> new SecurityPage(browser).removePassword()), browser);

    assertThat(notices(alice)).containsExactly("Your password was removed.");
  }
}
