package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReplacingTheLastPasskeyTest extends SignInMethodsFixture {

  private static final String PASSWORD = "a brand new password";
  private static final String PAGE = "/me/security";

  @Test
  void thePageShowsThePasskeyAndTheCid() {
    var alice = passwordless("alice");
    var passkey = given.passkey(alice);

    var shown = securityPage(alice).showReplaceLastPasskey();

    assertThat(shown.getLocation()).isEmpty();
    assertThat(shown.getCid()).isEqualTo("alice");
    assertThat(shown.getPasskey().getCredentialId()).isEqualTo(passkey.credentialId());
    assertThat(shown.getPasskey().getLabel()).isEqualTo("Phone of alice");
  }

  @Test
  void thePageIsOnlyForMembersWithOnePasskey() {
    var none = given.member("alice");
    var two = passwordless("bruno");
    given.passkey(two);
    given.passkey(two);
    var admin = given.admin("carol");

    for (var person : List.of(none, two, admin)) {
      var shown = securityPage(person).showReplaceLastPasskey();
      assertThat(shown.getLocation()).as(person.cid()).isEqualTo(PAGE);
      assertThat(shown.hasPasskey()).as(person.cid()).isFalse();
    }
  }

  @Test
  void theNewPasswordReplacesThePasskeyAndSignsOut() {
    var alice = passwordless("alice");
    var passkey = given.passkey(alice);
    var browser = signIn(alice);

    var refused =
        refused(
            () -> new SecurityPage(browser).replaceLastPasskey(passkey.credentialId(), PASSWORD));

    assertSignedOut(refused, browser);
    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(browser().enterPassword(alice.cid(), PASSWORD).location()).doesNotContain("error");
    assertThat(notices(alice))
        .containsExactly("Your last passkey was removed, and you now sign in with a password.");
  }

  @Test
  void theSameBrowserThenSignsInWithoutACodeByEmail() {
    var alice = passwordless("alice");
    var passkey = given.passkey(alice);
    var browser = signIn(alice);

    refused(() -> new SecurityPage(browser).replaceLastPasskey(passkey.credentialId(), PASSWORD));
    browser.enterPassword(alice.cid(), PASSWORD);
    browser.get("/login/email");

    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void theNewPasswordMustBeLongEnoughAndTypedTwice() {
    var alice = passwordless("alice");
    var id = given.passkey(alice).credentialId();
    var browser = signIn(alice);
    var page = new SecurityPage(browser);
    var before = stored(alice);

    assertThat(refused(() -> page.replaceLastPasskey(id, "elevenchars")).fields())
        .isEqualTo(Map.of("newPassword", "The password must be at least 12 characters long."));
    assertThat(refused(() -> page.replaceLastPasskey(id, "å".repeat(37))).fields())
        .isEqualTo(
            Map.of(
                "newPassword",
                "The password is too long. Use at most 72 characters, fewer with accented letters."));
    assertThat(refused(() -> page.replaceLastPasskey(id, PASSWORD, "another password")).fields())
        .isEqualTo(Map.of("confirmPassword", "The passwords were not the same."));

    assertThat(browser.isSignedIn()).isTrue();
    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void aPasskeyThatIsNoLongerTheOnlyOneIsKept() {
    var alice = passwordless("alice");
    var passkey = given.passkey(alice);
    var browser = signIn(alice);
    given.passkey(alice);
    var before = stored(alice);

    var location = new SecurityPage(browser).replaceLastPasskey(passkey.credentialId(), PASSWORD);

    assertThat(location).isEqualTo(PAGE);
    assertThat(browser.isSignedIn()).isTrue();
    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void anotherLastPasskeyThanTheOneShownIsKept() {
    var alice = passwordless("alice");
    given.passkey(alice);
    var before = stored(alice);

    assertThat(securityPage(alice).replaceLastPasskey("removed", PASSWORD)).isEqualTo(PAGE);

    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void anAdminGetsNoPassword() {
    var alice = given.admin("alice");
    given.admin("bruno");
    given.noPassword(alice);
    var before = stored(alice);

    var location = securityPage(alice).replaceLastPasskey(before.passkeys().getFirst(), PASSWORD);

    assertThat(location).isEqualTo(PAGE);
    assertThat(stored(alice)).isEqualTo(before);
  }
}
