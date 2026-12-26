package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.Redirect;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import java.net.http.HttpRequest.BodyPublishers;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A page gets its token from GetSession and sends it with everything it changes. */
class CsrfTest extends GammaTest {

  private static final String STORED_TOKEN =
      "sessionAttr:org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository.CSRF_TOKEN";

  @Test
  void aCallWithAStaleTokenLoadsItsPageAgain() {
    var alice = signIn(given.member("alice")).on("/groups?q=1");
    alice.csrf();

    var answer = getMe(alice, "stale");

    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.body())
        .isEqualTo(
            "{\"code\":\"unauthenticated\",\"message\":\"Load the page again\","
                + "\"details\":[{\"type\":\"gamma.web.v1.Redirect\","
                + "\"value\":\"CgsvZ3JvdXBzP3E9MRAB\"}]}");
    assertThat(redirect(answer))
        .isEqualTo(Redirect.newBuilder().setLocation("/groups?q=1").setReload(true).build());
  }

  @Test
  void aPageOfAnotherSiteIsNeverLoaded() {
    var alice = signIn(given.member("alice")).on("https://evil.example/");

    assertThat(redirect(getMe(alice, "stale")))
        .isEqualTo(Redirect.newBuilder().setLocation("/").setReload(true).build());
  }

  @Test
  void beingSentToASignInStepIsNoReload() {
    var browser = signIn(given.member("alice"), Duration.ZERO, Factor.PASSWORD);

    var redirect = redirect(getMe(browser, browser.csrf()));

    assertThat(redirect.getLocation()).startsWith("/login/email?return-to=");
    assertThat(redirect.getReload()).isFalse();
  }

  @Test
  void aRefusedTokenLeavesTheSessionWithoutOne() {
    var alice = signIn(given.member("alice"));

    assertThat(redirect(getMe(alice, "stale")).getReload()).isTrue();

    assertThat(storedToken(alice)).isFalse();
    alice.session();
    assertThat(storedToken(alice)).as("the attribute has this name").isTrue();
  }

  @Test
  void aRefusedTokenStartsNoSession() {
    var browser = browser();

    var answer = getMe(browser, "stale");

    assertThat(redirect(answer).getReload()).isTrue();
    assertThat(answer.headers().allValues("Set-Cookie")).isEmpty();
    assertThat(redis.keys("*")).isEmpty();
  }

  @Test
  void aNewTabStillSignsInAfterAnOldTabWasRefused() {
    given.member("alice");
    var browser = browser();
    String newTab = browser.session().getCsrfToken();

    getMe(browser, "token of the old tab");
    var answer = logIn(browser, newTab);

    assertThat(answer.location()).doesNotContain("error");
    assertThat(browser.get("/login/email").status()).isEqualTo(200);
  }

  @Test
  void everyTabKeepsItsToken() {
    var alice = signIn(given.member("alice"));
    String first = alice.session().getCsrfToken();
    String second = alice.session().getCsrfToken();

    assertThat(first).as("masked differently every time").isNotEqualTo(second);
    assertThat(getMe(alice, first).status()).isEqualTo(200);
    assertThat(getMe(alice, second).status()).isEqualTo(200);
  }

  @Test
  void theTokenFromBeforeASignInIsWorthlessAfterIt() {
    given.member("alice");
    var browser = browser();
    String before = browser.session().getCsrfToken();
    logIn(browser, before);

    assertThat(redirect(getMe(browser, before)).getReload()).isTrue();
    assertThat(redirect(getMe(browser, browser.csrf())).getReload()).isFalse();
  }

  @Test
  void theTokenFromBeforeASignInWithAPasskeyIsWorthlessToo() {
    var phone = given.passkey(given.member("alice"));
    var browser = browser();
    String before = browser.session().getCsrfToken();

    phone.signIn(browser);

    assertThat(browser.isSignedIn()).isTrue();
    assertThat(redirect(getMe(browser, before)).getReload()).isTrue();
    assertThat(getMe(browser, browser.csrf()).status()).isEqualTo(200);
  }

  @Test
  void aFormWithoutAGoodTokenIsRefusedAndSaysWhy() {
    given.member("alice");
    var browser = browser();

    var answer = logIn(browser, "stale");

    assertThat(answer.status()).isEqualTo(403);
    assertThat(answer.header("X-Gamma-Csrf-Rejected")).isEqualTo("true");
    assertThat(answer.body()).contains("gamma-error-status\" content=\"403\"");
    assertThat(answer.headers().allValues("Set-Cookie")).isEmpty();
    assertThat(redis.keys("*")).isEmpty();
    assertThat(browser.isSignedIn()).isFalse();
  }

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
  void noFormWorksWithoutAToken(String form) {
    var alice = signIn(given.member("alice"));

    var answer = submit(alice, form, Browser.form("username", "alice", "password", Given.PASSWORD));

    assertThat(answer.status()).isEqualTo(403);
    assertThat(answer.header("X-Gamma-Csrf-Rejected")).isEqualTo("true");
    assertThat(alice.isSignedIn()).isTrue();
  }

  @Test
  void anotherRefusalDoesNotBlameTheToken() {
    var alice = signIn(given.member("alice"));

    var answer = alice.postJson("/webauthn/register/nothing", "{}");

    assertThat(answer.status()).isEqualTo(302);
    assertThat(answer.location()).isEqualTo("/");
    assertThat(answer.header("X-Gamma-Csrf-Rejected")).isNull();
  }

  private static Page getMe(Browser browser, String token) {
    return browser.send(
        browser
            .request("/rpc/gamma.web.v1.MeService/GetMe")
            .header("Content-Type", "application/proto")
            .header("Connect-Protocol-Version", "1")
            .header("Origin", Browser.ORIGIN)
            .header("Sec-Fetch-Site", "same-origin")
            .header("X-CSRF-TOKEN", token)
            .POST(BodyPublishers.noBody())
            .build());
  }

  private static Page logIn(Browser browser, String token) {
    return submit(
        browser,
        "/login",
        Browser.form("username", "alice", "password", Given.PASSWORD, "_csrf", token));
  }

  private static Page submit(Browser browser, String path, String form) {
    return browser.send(
        browser
            .request(path)
            .header("Accept", "text/html")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString(form))
            .build());
  }

  private static Redirect redirect(Page answer) {
    var value = Pattern.compile("\"value\":\"([^\"]+)\"").matcher(answer.body());
    assertThat(value.find()).as(answer.body()).isTrue();
    try {
      return Redirect.parseFrom(Base64.getDecoder().decode(value.group(1)));
    } catch (com.google.protobuf.InvalidProtocolBufferException unreadable) {
      throw new AssertionError(unreadable);
    }
  }

  private boolean storedToken(Browser browser) {
    return redis
        .opsForHash()
        .hasKey("spring:session:sessions:" + browser.sessionId(), STORED_TOKEN);
  }
}
