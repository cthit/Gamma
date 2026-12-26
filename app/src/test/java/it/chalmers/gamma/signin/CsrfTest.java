package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.net.http.HttpRequest.BodyPublishers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The forms take only what a page of Gamma sent. */
class CsrfTest extends SignInTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/login",
        "/login/totp",
        "/login/email",
        "/login/email/resend",
        "/login/recovery",
        "/login/webauthn",
        "/webauthn/authenticate/options",
        "/webauthn/register/options",
        "/admin-recovery",
        "/logout"
      })
  void aFormWithoutATokenIsRefused(String form) {
    var browser = signIn(given.member("alice"));

    var answer = submit(browser, form, "username=alice&password=" + Given.PASSWORD);

    assertThat(answer.status()).isEqualTo(403);
    assertThat(answer.header("X-Gamma-Csrf-Rejected")).isEqualTo("true");
    assertThat(isSignedIn(browser)).isTrue();
  }

  @Test
  void aRefusedFormStartsNoSession() {
    var answer = submit(browser(), "/login", "username=alice&password=x&_csrf=made-up");

    assertThat(answer.status()).isEqualTo(403);
    assertThat(answer.headers().allValues("Set-Cookie")).isEmpty();
    assertThat(redis.keys("spring:session:*")).isEmpty();
  }

  @Test
  void anotherRefusalIsNotAboutTheToken() {
    var browser = signIn(given.member("alice"));

    var answer = browser.postJson("/webauthn/register/anything", "{}");

    assertThat(answer.header("X-Gamma-Csrf-Rejected")).isNull();
    assertThat(path(answer)).isEqualTo("/");
  }

  @Test
  void theTokenFromBeforeSigningInDoesNotWorkAfter() {
    var alice = memberWithTotp("alice");
    var browser = browser();
    String before = browser.csrf();
    enterPassword(browser, alice);

    var answer = submit(browser, "/login/totp", "code=" + totp(TOTP_SECRET) + "&_csrf=" + before);

    assertThat(answer.status()).isEqualTo(403);
    assertThat(isSignedIn(browser)).isFalse();
  }

  @Test
  void everyTabKeepsItsToken() {
    var alice = given.member("alice");
    var browser = browser();
    String firstTab = browser.session().getCsrfToken();
    String secondTab = browser.session().getCsrfToken();
    submit(browser, "/login", password(alice, "of-an-older-page"));

    var answer = submit(browser, "/login", password(alice, firstTab));

    assertThat(path(answer)).isEqualTo("/");
    assertThat(secondTab).isNotEqualTo(firstTab);
  }

  private static String password(Person person, String token) {
    return "username=" + person.cid() + "&password=" + Given.PASSWORD + "&_csrf=" + token;
  }

  private static Page submit(Browser browser, String form, String body) {
    return browser.send(
        browser
            .request(form)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString(body.replace(" ", "+")))
            .build());
  }
}
