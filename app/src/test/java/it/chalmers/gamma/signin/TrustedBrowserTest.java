package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class TrustedBrowserTest extends SignInTest {

  private static final String COOKIE = "gamma-trusted-browser";

  @Test
  void aBrowserThatIsRememberedIsNotAskedForACode() {
    var alice = given.member("alice");
    var browser = browser();
    String cookie = remember(browser, alice);

    var later = browser().setCookie(COOKIE, cookie);
    enterPassword(later, alice);
    assertThat(later.get("/me").path()).isEqualTo("/login/email");
    assertThat(later.get("/login/email").path()).isEqualTo("/me");

    assertThat(later.isSignedIn()).isTrue();
    assertThat(mailTo(alice.email())).hasSize(1);
  }

  @Test
  void theCookieGoesOnlyToTheSignInPagesAndNamesNobody() {
    var alice = given.member("alice");
    var browser = mailed(alice);

    var answer = browser.post("/login/email", "code", "482913", "remember", "");

    String cookie =
        setCookies(answer).stream().filter(c -> c.startsWith(COOKIE)).findFirst().orElseThrow();
    assertThat(cookie)
        .contains("; Path=/login;")
        .contains("; Max-Age=2592000;")
        .contains("; Secure")
        .contains("; HttpOnly")
        .contains("; SameSite=Lax")
        .doesNotContain(alice.id())
        .doesNotContain("alice");
  }

  @Test
  void aBrowserIsRememberedOnlyWhenAskedTo() {
    var browser = mailed(given.member("alice"));

    var answer = enterEmailCode(browser, "482913");

    assertThat(setCookies(answer)).noneMatch(cookie -> cookie.startsWith(COOKIE));
  }

  @Test
  void severalPeopleCanBeRememberedButOnlyTheyAre() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    var cecil = given.member("cecil");
    var browser = browser();
    remember(browser, alice);
    String cookie = remember(browser, bruno);

    assertThat(isTrusted(cookie, alice)).isTrue();
    assertThat(isTrusted(cookie, bruno)).isTrue();
    assertThat(isTrusted(cookie, cecil)).isFalse();
  }

  @Test
  void theLastFivePeopleAreRemembered() {
    var browser = browser();
    var first = given.member("first");
    var others =
        Stream.of("second", "third", "fourth", "fifth").map(cid -> given.member(cid)).toList();
    remember(browser, first);
    for (var other : others) remember(browser, other);

    revokeSessions(others.getLast());
    String again = remember(browser, others.getLast());
    var sixth = given.member("sixth");
    String withSixth = remember(browser, sixth);

    assertThat(isTrusted(again, first)).as("nobody leaves for someone who was there").isTrue();
    assertThat(isTrusted(withSixth, first)).isFalse();
    assertThat(others).allMatch(other -> isTrusted(withSixth, other));
    assertThat(isTrusted(withSixth, sixth)).isTrue();
  }

  /**
   * Model the gap between accepting a code and writing the response, without racing two threads.
   */
  @Test
  void aRevocationWhileTheCodeIsBeingCheckedPreventsTrust(@Autowired TrustedBrowsers browsers) {
    var alice = given.member("alice");
    var response = new MockHttpServletResponse();
    var signIn =
        UsernamePasswordAuthenticationToken.authenticated(
            alice.id(), null, List.of(SessionGeneration.of(0)));
    var shownAt = Instant.now();

    revokeSessions(alice);
    var previous = SecurityContextHolder.getContext();
    try {
      var context = SecurityContextHolder.createEmptyContext();
      context.setAuthentication(signIn);
      SecurityContextHolder.setContext(context);
      browsers.trustSignIn(shownAt, new MockHttpServletRequest(), response);
    } finally {
      SecurityContextHolder.setContext(previous);
    }

    assertThat(response.getHeaders("Set-Cookie")).noneMatch(cookie -> cookie.startsWith(COOKIE));
  }

  @Test
  void revokingTheSessionsEndsTheTrustUntilTheNextCode() {
    var alice = given.member("alice");
    String before = remember(browser(), alice);

    revokeSessions(alice);

    assertThat(isTrusted(before, alice)).isFalse();
    assertThat(isTrusted(remember(browser(), alice), alice)).isTrue();
  }

  @Test
  void theTrustEndsAfterThirtyDays() {
    var alice = given.member("alice");
    var ending = Instant.now().minus(Duration.ofDays(30));

    assertThat(isTrusted(secrets().trustedBrowser(alice, ending.plusSeconds(60), 0), alice))
        .isTrue();
    assertThat(isTrusted(secrets().trustedBrowser(alice, ending, 0), alice)).isFalse();
  }

  @Test
  void aTimeInTheFutureIsNotTrusted() {
    var alice = given.member("alice");
    var now = Instant.now();

    assertThat(isTrusted(secrets().trustedBrowser(alice, now.plusSeconds(240), 0), alice)).isTrue();
    assertThat(isTrusted(secrets().trustedBrowser(alice, now.plusSeconds(360), 0), alice))
        .isFalse();
  }

  @Test
  void aCookieFromBeforeGenerationsIsTrustedUntilTheFirstRevocation() {
    var alice = given.member("alice");
    String cookie = secrets().oldTrustedBrowser(alice, Instant.now());
    assertThat(isTrusted(cookie, alice)).isTrue();

    revokeSessions(alice);

    assertThat(isTrusted(cookie, alice)).isFalse();
  }

  @Test
  void whatIsNotSignedByGammaIsIgnored() {
    var alice = given.member("alice");
    String real = secrets().trustedBrowser(alice, Instant.now(), 0);
    revokeSessions(alice);

    assertThat(isTrusted("garbage", alice)).isFalse();
    assertThat(isTrusted("1.2.3~~.", alice)).isFalse();
    assertThat(isTrusted(real.replaceFirst("\\.0\\.", ".1."), alice)).isFalse();
    assertThat(isTrusted("garbage~" + secrets().trustedBrowser(alice, Instant.now(), 1), alice))
        .isTrue();
  }

  @Test
  void theTrustReplacesTheCodeWhenConfirmingToo() {
    var alice = given.member("alice");
    var browser =
        signedInEarlier(alice).setCookie(COOKIE, secrets().trustedBrowser(alice, Instant.now(), 0));
    enterPassword(browser, alice);
    assertThat(browser.get("/me/security").path()).isEqualTo("/login/email");

    assertThat(browser.get("/login/email").path()).isEqualTo("/me/security");

    assertThat(browser.get("/me/security").status()).isEqualTo(200);
    assertThat(mailTo(alice.email())).isEmpty();
  }

  @Test
  void theTrustDoesNotReplaceTheAppOrThePasskey() {
    var member = memberWithTotp("alice");
    var admin = given.admin("adam");

    assertThat(isTrusted(secrets().trustedBrowser(member, Instant.now(), 0), member)).isFalse();
    assertThat(isTrusted(secrets().trustedBrowser(admin, Instant.now(), 0), admin)).isFalse();
  }

  private Browser mailed(Person person) {
    return mailed(browser(), person);
  }

  private Browser mailed(Browser browser, Person person) {
    enterPassword(browser, person);
    nextEmailCode(browser, person, "482913", Duration.ZERO);
    browser.get("/login/email");
    return browser;
  }

  /** Signs in and ticks the box. Returns the cookie. */
  private String remember(Browser browser, Person person) {
    mailed(browser, person).post("/login/email", "code", "482913", "remember", "");
    return browser.cookie(COOKIE);
  }

  /** Whether the password alone signs in with this cookie. */
  private boolean isTrusted(String cookie, Person person) {
    var browser = browser().setCookie(COOKIE, cookie);
    enterPassword(browser, person);
    browser.get("/login/email");
    return browser.isSignedIn();
  }

  private static List<String> setCookies(Page page) {
    return page.headers().allValues("Set-Cookie");
  }
}
