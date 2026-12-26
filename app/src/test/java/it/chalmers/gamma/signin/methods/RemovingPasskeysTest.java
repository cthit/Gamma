package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RemovingPasskeysTest extends SignInMethodsFixture {

  static final String REPLACE_LAST = "/me/security/passkeys/replace-with-password";

  @Test
  void removingOneOfTwoPasskeysSignsOutAndKeepsTheOther() {
    var alice = passwordless("alice");
    var lost = given.passkey(alice);
    var kept = given.passkey(alice);
    var browser = signIn(alice);

    var refused = refused(() -> new SecurityPage(browser).removePasskey(lost.credentialId()));

    assertSignedOut(refused, browser);
    assertThat(notices(alice)).containsExactly("A passkey was removed from your account.");
    assertThat(lost.signIn(browser()).status()).isEqualTo(401);
    assertThat(kept.signIn(browser()).body()).contains("\"authenticated\":true");
  }

  @Test
  void theNoticeSaysWhatToDoIfItWasSomeoneElse() {
    var alice = given.member("alice");
    var passkey = given.passkey(alice);

    refused(() -> securityPage(alice).removePasskey(passkey.credentialId()));

    var mail = lastMailTo("alice@example.org");
    assertThat(mail.subject())
        .isEqualTo("Your sign-in security at the IT division of Chalmers changed");
    assertThat(mail.body())
        .isEqualTo(
            """
            The sign-in security of account alice changed.

            A passkey was removed from your account.

            If you did not do this, contact ita@chalmers.it immediately.\
            """);
  }

  @Test
  void removingAPasskeyThatIsAlreadyGoneSignsOutButChangesNothing() {
    var alice = passwordless("alice");
    given.passkey(alice);
    var browser = signIn(alice);
    var before = stored(alice);

    var refused = refused(() -> new SecurityPage(browser).removePasskey("unknown"));

    assertSignedOut(refused, browser);
    assertThat(stored(alice)).isEqualTo(before);
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  void someoneElsesPasskeyIsNotRemoved() {
    var alice = given.member("alice");
    given.passkey(alice);
    var bruno = given.member("bruno");
    var passkeyOfBruno = given.passkey(bruno);
    var before = stored(bruno);

    refused(() -> securityPage(alice).removePasskey(passkeyOfBruno.credentialId()));

    assertThat(stored(bruno)).isEqualTo(before);
    assertThat(stored(alice).passkeys()).hasSize(1);
  }

  @Test
  void theLastPasskeyMayGoWhenThereIsAPassword() {
    var alice = given.member("alice");
    var passkey = given.passkey(alice);
    var browser = signIn(alice);

    var refused = refused(() -> new SecurityPage(browser).removePasskey(passkey.credentialId()));

    assertSignedOut(refused, browser);
    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(stored(alice).password()).isNotNull();
  }

  @Test
  void theLastPasskeyIsReplacedWithAPasswordInstead() {
    var alice = passwordless("alice");
    var passkey = given.passkey(alice);
    var browser = signIn(alice);
    var before = stored(alice);

    assertThat(new SecurityPage(browser).removePasskey(passkey.credentialId()))
        .isEqualTo(REPLACE_LAST);

    assertThat(browser.isSignedIn()).isTrue();
    assertThat(stored(alice)).isEqualTo(before);
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  void anAdminMayRemoveTheirLastPasskeyWhileAnotherAdminCanSignIn() {
    var alice = given.admin("alice");
    given.noPassword(alice);
    given.admin("bruno");
    var browser = signIn(alice);

    var refused =
        refused(() -> new SecurityPage(browser).removePasskey(stored(alice).passkeys().getFirst()));

    assertSignedOut(refused, browser);
    assertThat(stored(alice).passkeys()).isEmpty();
  }

  @Test
  void theLastAdminWhoCanSignInKeepsTheirLastPasskey() {
    var alice = given.admin("alice");
    given.adminRights(given.member("nopasskey"));
    var locked = given.admin("bruno");
    db.update("UPDATE g_user SET locked=true WHERE user_id=?", locked.uuid());
    var browser = signIn(alice);
    var before = stored(alice);

    var refused =
        refused(() -> new SecurityPage(browser).removePasskey(before.passkeys().getFirst()));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo(
            "No admin would be able to sign in after this change, so it was not saved. At least one"
                + " admin who is not locked must have a passkey.");
    assertThat(browser.isSignedIn()).isTrue();
    assertThat(stored(alice)).isEqualTo(before);
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  void thePasskeyEndpointOfTheFrameworkRemovesNothing() {
    var alice = given.member("alice");
    var passkey = given.passkey(alice);
    var browser = signIn(alice);

    var answer =
        browser.send(
            browser
                .request("/webauthn/register/" + passkey.credentialId())
                .header("X-CSRF-TOKEN", browser.csrf())
                .DELETE()
                .build());

    assertThat(answer.status()).isEqualTo(302);
    assertThat(stored(alice).passkeys()).containsExactly(passkey.credentialId());
  }
}
