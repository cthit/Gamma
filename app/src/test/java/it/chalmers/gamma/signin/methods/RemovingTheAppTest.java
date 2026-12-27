package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RemovingTheAppTest extends SignInMethodsFixture {

  @Test
  void removingTheAppSignsOutAndRemovesTheRecoveryKeyWithIt() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    var browser = signIn(alice);

    assertSignedOut(refused(() -> new SecurityPage(browser).removeApp()), browser);

    assertThat(stored(alice).app()).isNull();
    assertThat(stored(alice).recoveryKey()).isNull();
    assertThat(stored(alice).password()).isNotNull();
    assertThat(notices(alice)).containsExactly("Your authenticator app was removed.");
  }

  @Test
  void removingTheAppKeepsTheRecoveryKeyWhenItIsTheOnlyWayBack() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);

    refused(() -> securityPage(alice).removeApp());

    assertThat(stored(alice).app()).isNull();
    assertThat(stored(alice).recoveryKey()).isNotNull();
  }

  @Test
  void removingAnAppThatIsNotThereAlsoSignsOutAndSendsANotice() {
    var alice = given.member("alice");
    var browser = signIn(alice);

    assertSignedOut(refused(() -> new SecurityPage(browser).removeApp()), browser);

    assertThat(notices(alice)).containsExactly("Your authenticator app was removed.");
  }
}
