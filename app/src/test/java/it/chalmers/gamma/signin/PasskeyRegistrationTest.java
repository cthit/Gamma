package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.PasskeyDevice;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasskeyRegistrationTest extends SignInTest {

  @Test
  void aPasskeyReplacesThePasswordAndTheAuthenticatorApp() {
    var alice = memberWithTotp("alice");
    var phone = new PasskeyDevice();

    var answer = phone.register(signIn(alice), "Phone");

    assertThat(answer.body()).contains("\"success\":true");
    assertThat(path(enterPassword(browser(), alice))).isEqualTo("/login?error");
    var browser = browser();
    phone.signIn(browser);
    assertThat(browser.session().getUser().getCid()).isEqualTo("alice");
    assertThat(count("g_user_totp", alice)).isZero();
    assertThat(lastMailTo(alice.email()).body()).contains("A passkey was added to your account.");
  }

  @Test
  void theBrowserIsToldWhoThePasskeyIsFor() {
    var alice = given.member("alice");

    var options = signIn(alice).postJson("/webauthn/register/options", "").body();

    assertThat(options)
        .contains("\"name\":\"alice\"")
        .contains("\"displayName\":\"Test 'alice' Person\"")
        .contains("\"residentKey\":\"required\"")
        .contains("\"userVerification\":\"required\"")
        .contains("\"id\":\"localhost\"")
        .doesNotContain(alice.id());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"label\":\" \"",
        "\"label\":\"1234567890123456789012345678901234567890123456789012345678901\"",
        "\"label\":null",
        "\"label\":7",
        "\"other\":\"Phone\""
      })
  void aPasskeyNeedsAUsableName(String label) {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var options = browser.postJson("/webauthn/register/options", "").body();
    String request = new PasskeyDevice().registration(options, "Phone");

    var answer =
        browser.postJson("/webauthn/register", request.replace("\"label\":\"Phone\"", label));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(passkeys()).isZero();
    assertThat(path(enterPassword(browser(), alice))).isEqualTo("/");
  }

  @Test
  void aNameOfSixtyCharactersIsKept() {
    String name = "a".repeat(60);

    new PasskeyDevice().register(signIn(given.member("alice")), name);

    assertThat(db.queryForObject("SELECT label FROM user_credentials", String.class))
        .isEqualTo(name);
  }

  @Test
  void whatIsNotJsonIsABadRequest() {
    var browser = signIn(given.member("alice"));

    assertThat(browser.postJson("/webauthn/register", "{").status()).isEqualTo(400);
  }

  @Test
  void addingAPasskeyNeedsARecentSignIn() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var options = browser.postJson("/webauthn/register/options", "").body();
    String request = new PasskeyDevice().registration(options, "Phone");
    stored(browser).makeOlder(Duration.ofMinutes(10).plusSeconds(1));

    assertThat(path(browser.postJson("/webauthn/register/options", "")))
        .isEqualTo("/login/confirm");
    assertThat(path(browser.postJson("/webauthn/register", request))).isEqualTo("/login/confirm");

    assertThat(passkeys()).isZero();
  }

  @Test
  void nobodyElseAddsAPasskey() {
    var alice = given.member("alice");

    var signingIn = withPassword(alice);
    var nobody = browser();

    assertThat(path(signingIn.postJson("/webauthn/register/options", "")))
        .isEqualTo("/login/email");
    assertThat(nobody.postJson("/webauthn/register/options", "").status()).isEqualTo(400);
    assertThat(path(nobody.postJson("/webauthn/register", "{}"))).isEqualTo("/login");
    assertThat(passkeys()).isZero();
  }

  @Test
  void whatOnePersonStartedTheNextCanNotFinish() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    given.passkey(bruno);
    var browser = signIn(alice);
    var options = browser.postJson("/webauthn/register/options", "").body();
    enterPassword(browser, bruno);
    nextEmailCode(browser, bruno, "482913", Duration.ZERO);
    browser.get("/login/email");
    enterEmailCode(browser, "482913");
    assertThat(browser.session().getUser().getCid()).isEqualTo("bruno");

    var answer =
        browser.postJson("/webauthn/register", new PasskeyDevice().registration(options, "Phone"));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(passkeys()).isEqualTo(1);
  }

  @Test
  void aPasskeyIsNotAddedToASessionThatIsRevokedMeanwhile() throws Exception {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var options = browser.postJson("/webauthn/register/options", "").body();
    String request = new PasskeyDevice().registration(options, "Phone");

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> browser.postJson("/webauthn/register", request));
      lock.awaitWaiter();
      lock.db().update("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", alice.uuid());
      lock.commit();
      assertThat(answer.answer().status()).isEqualTo(500);
    }

    assertThat(passkeys()).isZero();
    assertThat(path(enterPassword(browser(), alice))).isEqualTo("/");
  }

  @Test
  void anAdminMayAddTheFirstPasskeyWithJustThePassword() {
    var alice = given.member("alice");
    given.adminRights(alice);
    var browser = withPassword(alice);
    var phone = new PasskeyDevice();

    var answer = phone.register(browser, "Phone");

    assertThat(answer.body()).contains("\"success\":true");
    assertThat(isSignedIn(browser)).isFalse();
    phone.signIn(browser);
    assertThat(browser.session().getUser().getAdmin()).isTrue();
  }

  @Test
  void anAdminWithAnAppNeedsItsCodeForTheFirstPasskey() {
    var alice = memberWithTotp("alice");
    given.adminRights(alice);
    var earlierCode = signIn(alice, Duration.ofMinutes(11), Factor.PASSWORD, Factor.TOTP);
    enterPassword(earlierCode, alice);

    assertThat(path(earlierCode.postJson("/webauthn/register/options", "")))
        .isEqualTo("/login/totp");
    enterTotp(earlierCode, totp(TOTP_SECRET));

    assertThat(new PasskeyDevice().register(earlierCode, "Phone").body())
        .contains("\"success\":true");
  }

  @Test
  void anAdminWithAPasskeyCanNotAddAnotherWithThePassword() {
    var browser = withPassword(given.admin("adam"));

    assertThat(path(browser.postJson("/webauthn/register/options", "")))
        .isEqualTo("/login/confirm");
  }

  @Test
  void theFirstPasskeyOfAnAdminEndsTheirRecoveryKey() {
    var alice = given.member("alice");
    given.adminRights(alice);
    recoveryKey(alice);
    db.update("UPDATE g_user SET email_recovery=false WHERE user_id=?", alice.uuid());

    new PasskeyDevice().register(withPassword(alice), "Phone");

    assertThat(count("g_user_recovery_key", alice)).isZero();
  }

  @Test
  void aMemberKeepsTheRecoveryKeyOnlyWithoutRecoveryByEmail() {
    var byKey = given.member("alice");
    recoveryKey(byKey);
    db.update("UPDATE g_user SET email_recovery=false WHERE user_id=?", byKey.uuid());
    var byEmail = given.member("bruno");
    recoveryKey(byEmail);

    register(byKey);
    register(byEmail);

    assertThat(count("g_user_recovery_key", byKey)).isEqualTo(1);
    assertThat(count("g_user_recovery_key", byEmail)).isZero();
  }

  private void register(Person person) {
    Browser browser = signIn(person);
    Page answer = new PasskeyDevice().register(browser, "Phone");
    assertThat(answer.body()).contains("\"success\":true");
  }

  private int passkeys() {
    return db.queryForObject("SELECT count(*) FROM user_credentials", Integer.class);
  }

  private int count(String table, Person person) {
    return db.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE user_id=?", Integer.class, person.uuid());
  }
}
