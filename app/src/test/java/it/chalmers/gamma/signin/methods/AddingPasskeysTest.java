package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.PasskeyDevice;
import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class AddingPasskeysTest extends SignInMethodsFixture {

  @Test
  void aPasskeyReplacesThePasswordTheAppAndTheRecoveryKey() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    var passkey = new PasskeyDevice();

    assertAdded(passkey.register(signIn(alice), "Laptop"));

    var after = stored(alice);
    assertThat(after.passkeys()).containsExactly(passkey.credentialId());
    assertThat(after.password()).isNull();
    assertThat(after.app()).isNull();
    assertThat(after.recoveryKey()).isNull();
    assertThat(notices(alice)).containsExactly("A passkey was added to your account.");
  }

  @Test
  void theFirstPasskeyMustBeUsedToContinue() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var passkey = new PasskeyDevice();
    passkey.register(browser, "Laptop");

    assertThat(refused(() -> new SecurityPage(browser).show()).location())
        .startsWith("/login/confirm?");
    passkey.signIn(browser);

    var shown = new SecurityPage(browser).show();
    assertThat(shown.getPasskeysList()).hasSize(1);
    assertThat(shown.getPasskeys(0).getLabel()).isEqualTo("Laptop");
    assertThat(shown.getPasskeys(0).getAdded()).isNotEmpty();
    assertThat(shown.getHasPassword()).isFalse();
  }

  @Test
  void theRecoveryKeyStaysWhenItIsTheOnlyWayBack() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var key = stored(alice).recoveryKey();

    assertAdded(new PasskeyDevice().register(signIn(alice), "Laptop"));

    assertThat(stored(alice).recoveryKey()).isEqualTo(key);
  }

  @Test
  void anAdminNeverKeepsARecoveryKey() {
    var alice = given.admin("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);

    assertAdded(new PasskeyDevice().register(signIn(alice), "Laptop"));

    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void aNewAdminAddsTheFirstPasskeyWithOnlyThePassword() {
    var alice = given.member("alice");
    given.adminRights(alice);
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var browser = signIn(alice, Duration.ZERO, Factor.PASSWORD);
    var passkey = new PasskeyDevice();

    assertAdded(passkey.register(browser, "Laptop"));

    assertThat(stored(alice).password()).isNull();
    assertThat(stored(alice).recoveryKey()).isNull();
    assertThat(browser.isSignedIn()).isFalse();
    passkey.signIn(browser);
    assertThat(browser.session().getUser().getAdmin()).isTrue();
  }

  @Test
  void aNewAdminWithAnAppAlsoNeedsItsCode() {
    var alice = given.member("alice");
    given.adminRights(alice);
    given.authenticatorApp(alice);
    var browser = signIn(alice, Duration.ofMinutes(11), Factor.PASSWORD, Factor.TOTP);
    browser.enterPassword("alice", Given.PASSWORD);

    assertThat(new PasskeyDevice().register(browser, "Laptop").path()).isEqualTo("/login/totp");
    assertThat(stored(alice).passkeys()).isEmpty();

    browser.post("/login/totp", "code", totp(Given.TOTP_SECRET));
    assertAdded(new PasskeyDevice().register(browser, "Laptop"));
  }

  @Test
  void anAdminWithAPasskeyCannotAddAnotherWithThePassword() {
    var browser = signIn(given.admin("alice"), Duration.ZERO, Factor.PASSWORD);

    assertThat(options(browser).path()).isEqualTo("/login/confirm");
  }

  @Test
  void onlySomeoneWhoSignedInRecentlyAddsAPasskey() {
    var alice = given.member("alice");
    var recent = signIn(alice);
    String body = new PasskeyDevice().registration(options(recent).body(), "Laptop");
    var earlier = signedInEarlier(alice);

    assertThat(options(earlier).location()).contains("/login/confirm");
    assertThat(earlier.postJson("/webauthn/register", body).location()).contains("/login/confirm");
    assertThat(stored(alice).passkeys()).isEmpty();
  }

  @Test
  void nobodyAddsAPasskeyWithoutSigningIn() {
    var browser = browser();

    assertThat(options(browser).status()).isEqualTo(400);
    assertThat(browser.postJson("/webauthn/register", "{}").location()).endsWith("/login");
    browser.enterPassword(given.member("alice").cid(), Given.PASSWORD);
    assertThat(options(browser).path()).isEqualTo("/login/email");
  }

  @Test
  void theDeviceIsToldWhoseKeyItKeepsAndWhichKeysExist() {
    var alice = given.member("alice");
    var existing = given.passkey(alice);

    String options = options(signIn(alice)).body();

    assertThat(options)
        .contains("\"name\":\"alice\"")
        .contains("\"displayName\":\"Test 'alice' Person\"")
        .contains("\"id\":\"localhost\"")
        .contains("\"name\":\"Gamma\"")
        .contains("\"residentKey\":\"required\"")
        .contains("\"userVerification\":\"required\"")
        .contains(existing.credentialId())
        .doesNotContain(alice.id());
  }

  @Test
  void aLabelIsRequiredAndNotLongerThanSixtyCharacters() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var before = stored(alice);

    for (String label :
        new String[] {
          "", ",\"label\":null", ",\"label\":7", ",\"label\":\"  \"", label("a".repeat(61))
        }) {
      String valid = new PasskeyDevice().registration(options(browser).body(), "LABEL");
      String body = valid.replace(",\"label\":\"LABEL\"", label);
      assertThat(body).isNotEqualTo(valid);
      assertThat(browser.postJson("/webauthn/register", body).status())
          .as("Label " + label)
          .isEqualTo(400);
    }

    assertThat(stored(alice)).isEqualTo(before);
    assertAdded(new PasskeyDevice().register(browser, "a".repeat(60)));
  }

  @Test
  void somethingThatIsNotJsonIsABadRequest() {
    var browser = signIn(given.member("alice"));
    options(browser);

    assertThat(browser.postJson("/webauthn/register", "{").status()).isEqualTo(400);
  }

  @Test
  void aRegistrationStartedByAnotherUserInTheSameBrowserIsNotFinished() {
    var alice = given.member("alice");
    var bruno = passwordless("bruno");
    var passkeyOfBruno = given.passkey(bruno);
    var browser = signIn(alice);
    String started = new PasskeyDevice().registration(options(browser).body(), "Planted");
    passkeyOfBruno.signIn(browser);
    assertThat(browser.session().getUser().getCid()).isEqualTo("bruno");

    assertThat(browser.postJson("/webauthn/register", started).status()).isEqualTo(400);

    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(stored(bruno).passkeys()).containsExactly(passkeyOfBruno.credentialId());
  }

  @Test
  void aChallengeRegistersOnePasskey() {
    var alice = passwordless("alice");
    given.passkey(alice);
    var browser = signIn(alice);
    String options = options(browser).body();
    assertAdded(
        browser.postJson("/webauthn/register", new PasskeyDevice().registration(options, "One")));

    var again =
        browser.postJson("/webauthn/register", new PasskeyDevice().registration(options, "Two"));

    assertThat(again.status()).isEqualTo(400);
    assertThat(stored(alice).passkeys()).hasSize(2);
  }

  @Test
  void aPasskeyThatBelongsToSomeoneElseIsNotTakenOver() {
    var alice = given.member("alice");
    var passkey = given.passkey(alice);
    var bruno = given.member("bruno");
    var before = stored(bruno);

    var answer = passkey.register(signIn(bruno), "Mine now");

    assertRegistrationRefused(answer);
    assertThat(stored(alice).passkeys()).containsExactly(passkey.credentialId());
    assertThat(stored(bruno)).isEqualTo(before);
  }

  @Test
  @Tag("known-issue")
  void registeringAnotherPersonsPasskeyCurrentlyReturnsAnInternalError() {
    var passkey = given.passkey(given.member("alice"));

    var answer = passkey.register(signIn(given.member("bruno")), "Laptop");

    assertThat(answer.status()).isEqualTo(500);
  }

  @Test
  void theUserKeepsOneHandleForAllPasskeys() {
    var alice = passwordless("alice");
    var first = given.passkey(alice);
    var browser = signIn(alice);

    var second = new PasskeyDevice();
    second.register(browser, "Laptop");

    assertThat(count("user_entities")).isOne();
    assertThat(first.signIn(browser()).status()).isEqualTo(200);
    assertThat(second.signIn(browser()).status()).isEqualTo(200);
  }

  private static Page options(Browser browser) {
    return browser.postJson("/webauthn/register/options", "");
  }

  private static String label(String label) {
    return ",\"label\":\"" + label + "\"";
  }

  private static void assertAdded(Page page) {
    assertThat(page.body()).contains("\"success\":true");
  }
}
