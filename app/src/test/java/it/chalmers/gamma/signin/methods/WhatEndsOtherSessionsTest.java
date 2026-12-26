package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.PasskeyDevice;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Losing a way to sign in means that a stranger may have used it, so everyone is signed out, also
 * from the clients. New ways to sign in end nothing.
 */
class WhatEndsOtherSessionsTest extends SignInMethodsFixture {

  @Test
  void removingAPasskey() {
    var alice = passwordless("alice");
    String removed = given.passkey(alice).credentialId();
    given.passkey(alice);

    assertEndsSessions(alice, page -> refused(() -> page.removePasskey(removed)));
  }

  @Test
  void replacingTheLastPasskey() {
    var alice = passwordless("alice");
    String removed = given.passkey(alice).credentialId();

    assertEndsSessions(
        alice, page -> refused(() -> page.replaceLastPasskey(removed, "a brand new password")));
  }

  @Test
  void removingThePassword() {
    var alice = given.member("alice");
    given.passkey(alice);

    assertEndsSessions(alice, page -> refused(page::removePassword));
  }

  @Test
  void removingTheApp() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);

    assertEndsSessions(alice, page -> refused(page::removeApp));
  }

  @Test
  void replacingTheApp() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    given.recoveryKey(alice);

    assertEndsSessions(alice, page -> refused(() -> page.confirmApp(totp(page.newAppSecret()))));
  }

  @Test
  void theFirstAppEndsNothing() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.recoveryKey(alice);

    assertKeepsSessions(alice, page -> page.confirmApp(totp(page.newAppSecret())));
  }

  @Test
  void aNewPasskeyEndsNothing() {
    var alice = passwordless("alice");
    given.passkey(alice);

    assertKeepsSessions(
        alice, page -> new PasskeyDevice().register(signInWithPasskey(alice), "Laptop"));
  }

  @Test
  void aNewRecoveryKeyEndsNothing() {
    var alice = given.member("alice");
    given.passkey(alice);

    assertKeepsSessions(
        alice,
        page -> {
          page.startRecoveryKey();
          page.confirmRecoveryKey(page.showRecoveryKey().getRecoveryKey());
        });
  }

  @Test
  void turningEmailRecoveryOffAndOnEndsNothing() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.recoveryKey(alice);

    assertKeepsSessions(
        alice,
        page -> {
          page.turnOffEmailRecovery();
          page.confirmRecoveryKey(page.showRecoveryKey().getRecoveryKey());
          page.turnOnEmailRecovery();
        });
  }

  private void assertEndsSessions(Person person, Consumer<SecurityPage> change) {
    var bruno = given.member("bruno");
    givenGrant(bruno);
    var elsewhere = signIn(person);
    givenGrant(person);

    change.accept(securityPage(person));

    assertThat(elsewhere.isSignedIn()).isFalse();
    assertThat(hasGrant(person)).isFalse();
    assertThat(hasGrant(bruno)).isTrue();
  }

  private void assertKeepsSessions(Person person, Consumer<SecurityPage> change) {
    var elsewhere = signInWithPasskey(person);
    givenGrant(person);
    var before = stored(person);

    change.accept(new SecurityPage(signInWithPasskey(person)));

    assertThat(stored(person)).isNotEqualTo(before);
    assertThat(elsewhere.isSignedIn()).isTrue();
    assertThat(hasGrant(person)).isTrue();
  }

  private Browser signInWithPasskey(Person person) {
    return signIn(person, Duration.ZERO, Factor.PASSKEY);
  }
}
