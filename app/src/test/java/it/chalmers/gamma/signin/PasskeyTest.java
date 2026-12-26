package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.PasskeyDevice;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PasskeyTest extends SignInTest {

  @Test
  void aPasskeyIsEnoughToSignIn() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    given.noPassword(alice);
    var browser = browser();

    var answer = phone.signIn(browser);

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body()).contains("\"authenticated\":true").contains("\"redirectUrl\":\"/\"");
    assertThat(browser.session().getUser().getHasPassword()).isFalse();
    assertThat(browser.get("/").status()).isEqualTo(200);
    assertThat(usesOf(phone)).isEqualTo(1);
  }

  @Test
  void someoneWithAPasskeyCanNotConfirmWithAnotherPersonsPasskey() {
    var browser = signIn(given.admin("adam"));

    var answer = given.passkey(given.member("alice")).signIn(browser);

    assertThat(answer.status()).isEqualTo(401);
    assertThat(browser.session().getUser().getCid()).isEqualTo("adam");
  }

  @Test
  void aPasskeySignsInAsItsOwnerInsteadOfSomeoneWithoutOne() {
    var browser = signIn(given.member("bruno"));

    given.passkey(given.member("alice")).signIn(browser);

    assertThat(browser.session().getUser().getCid()).isEqualTo("alice");
  }

  @Test
  void aPasskeyOfSomeoneElseIsRefusedBeforeItIsChecked() {
    var phone = given.passkey(given.member("alice"));
    given.passkey(given.member("bruno"));
    String brunos =
        db.queryForObject("SELECT id FROM user_entities WHERE display_name='bruno'", String.class);
    var browser = browser();

    var other = send(browser, assertion(phone, browser).replaceFirst(handle(), brunos));
    var none =
        send(browser, assertion(phone, browser).replaceFirst(",\"userHandle\":\"[^\"]*\"", ""));

    assertThat(other.status()).isEqualTo(401);
    assertThat(none.status()).isEqualTo(401);
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(usesOf(phone)).isZero();
  }

  @Test
  void aLockedAccountIsRefusedBeforeItsPasskeyIsChecked() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    given.locked(alice);
    var browser = browser();

    var answer = phone.signIn(browser);

    assertThat(answer.status()).isEqualTo(401);
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(usesOf(phone)).isZero();
  }

  @Test
  void anAnswerWorksOnce() {
    var phone = given.passkey(given.member("alice"));
    var browser = browser();
    String assertion = assertion(phone, browser);
    assertThat(send(browser, assertion).status()).isEqualTo(200);
    var other = browser();
    phone.signIn(other);

    assertThat(send(browser, assertion).status()).isEqualTo(401);
    assertThat(send(other, assertion).status()).isEqualTo(401);
  }

  @Test
  void aCopiedPasskeyIsNoticedByItsCounter() {
    var phone = given.passkey(given.member("alice"));
    db.update("UPDATE user_credentials SET signature_count=5");
    var browser = browser();

    assertThat(phone.signIn(browser).status()).isEqualTo(401);

    assertThat(browser.isSignedIn()).isFalse();
    assertThat(usesOf(phone)).isEqualTo(5);
  }

  @Test
  void aCopyThatIsUsedAtTheSameMomentIsNoticedToo() {
    var phone = given.passkey(given.member("alice"));
    var browser = browser();

    var answer =
        signInWhile(
            phone, browser, db -> db.update("UPDATE user_credentials SET signature_count=1"));

    assertThat(answer.status()).isEqualTo(401);
    assertThat(browser.isSignedIn()).isFalse();
  }

  @Test
  void aPasskeyThatDoesNotCountSignsInEveryTime() {
    var phone = given.passkey(given.member("alice"));
    phone.stopCounting();

    assertThat(phone.signIn(browser()).status()).isEqualTo(200);
    assertThat(phone.signIn(browser()).status()).isEqualTo(200);
  }

  @Test
  void itIsRememberedWhenAPasskeyWasLastUsed() {
    var phone = given.passkey(given.member("alice"));
    db.update("UPDATE user_credentials SET last_used='2020-01-01'");

    phone.signIn(browser());

    assertThat(count("user_credentials WHERE last_used>'2020-01-02'")).isOne();
  }

  @Test
  void theDeviceIsAskedToCheckWhoHoldsIt() {
    var options = browser().postJson("/webauthn/authenticate/options", "");

    assertThat(options.body()).contains("\"userVerification\":\"required\"");
  }

  @Test
  void anAnswerThatIsNoPasskeyIsRefused() {
    var browser = browser();
    browser.postJson("/webauthn/authenticate/options", "");

    assertThat(browser.postJson("/login/webauthn", "{}").status()).isEqualTo(401);
  }

  @Test
  void sessionsRevokedDuringTheCheckStayRevoked() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    var browser = browser();

    var answer =
        signInWhile(
            phone,
            browser,
            db ->
                db.update(
                    "UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", alice.uuid()));

    assertThat(answer.status()).isEqualTo(401);
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(phone.signIn(browser).status()).isEqualTo(200);
  }

  @Test
  void aPasskeyRemovedDuringTheCheckDoesNotSignIn() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    var laptop = given.passkey(alice);
    var browser = browser();

    var answer =
        signInWhile(
            phone,
            browser,
            db -> {
              db.update(
                  "UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", alice.uuid());
              db.update("DELETE FROM user_credentials WHERE credential_id=?", phone.credentialId());
            });

    assertThat(answer.status()).isEqualTo(401);
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(laptop.signIn(browser).status()).isEqualTo(200);
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void anAccountLockedDuringTheCheckDoesNotSignIn() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    var browser = browser();

    var answer =
        signInWhile(
            phone,
            browser,
            db -> db.update("UPDATE g_user SET locked=true WHERE user_id=?", alice.uuid()));

    assertThat(answer.status()).isEqualTo(401);
    assertThat(browser.isSignedIn()).isFalse();
  }

  /** Changes something after the signature was checked and before the session is made. */
  private Page signInWhile(PasskeyDevice device, Browser browser, Consumer<JdbcTemplate> change) {
    String assertion = assertion(device, browser);
    return hold(
            "SELECT 1 FROM user_credentials WHERE credential_id=? FOR UPDATE",
            device.credentialId())
        .during(() -> send(browser, assertion), change);
  }

  private static String assertion(PasskeyDevice device, Browser browser) {
    return device.assertion(browser.postJson("/webauthn/authenticate/options", "").body());
  }

  private static Page send(Browser browser, String assertion) {
    return browser.postJson("/login/webauthn", assertion);
  }

  private static String handle() {
    return "(?<=\"userHandle\":\")[^\"]*";
  }

  private int usesOf(PasskeyDevice device) {
    return db.queryForObject(
        "SELECT signature_count FROM user_credentials WHERE credential_id=?",
        Integer.class,
        device.credentialId());
  }
}
