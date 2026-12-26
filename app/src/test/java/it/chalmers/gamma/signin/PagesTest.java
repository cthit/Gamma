package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Page;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which addresses answer with the web interface, and to whom. */
class PagesTest extends SignInTest {

  private static final String BROWSER = "text/html,application/xhtml+xml,*/*;q=0.8";

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {"/me/security | " + BROWSER, "/groups/abc | */*", "/ | text/*", "/ |"})
  void everyPageIsTheWebInterface(String path, String accept) {
    var browser = signIn(given.member("alice"));

    var page = get(browser, path, accept);

    assertThat(page.status()).isEqualTo(200);
    assertThat(page.header("Content-Type")).startsWith("text/html");
    assertThat(page.header("X-Gamma-Shell")).isEqualTo("page");
  }

  @ParameterizedTest
  @ValueSource(strings = {"application/json", "text/html;q=0, application/json", "nonsense"})
  void aProgramIsToldThatThereIsNothing(String accept) {
    var browser = signIn(given.member("alice"));

    var answer = get(browser, "/groups/abc", accept);

    assertThat(answer.status()).isEqualTo(404);
  }

  @ParameterizedTest
  @CsvSource({
    "/api/nope, 401",
    "/%61pi/nope, 401",
    "/rpc/nope, 405",
    "/%72pc/nope, 405",
    "/images/nope, 404",
    "/%69mages/nope, 404",
    "/assets/index-0ld.js, 404",
    "/assets/index-0ld.css, 404",
    "/%61ssets/index-0ld.js, 404",
    "/img/gone.svg, 404"
  })
  void whatIsNoPageIsNeverAnsweredWithTheWebInterface(String path, int status) {
    var answer = signIn(given.member("alice")).get(path);

    assertThat(answer.status()).isEqualTo(status);
  }

  @Test
  void anUnknownPathOfTheApiIsNotFound() {
    var program = with(given.apiKey("INFO"));

    assertThat(program.getJson("/api/info/v1/nope").status()).isEqualTo(404);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/login", "/login/recovery", "/privacy", "/user-agreement"})
  void somePagesAreForEveryone(String path) {
    assertThat(browser().get(path).status()).isEqualTo(200);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/activate-cid",
        "/email-sent",
        "/register",
        "/register/confirm-email",
        "/forgot-password",
        "/forgot-password/finalize",
        "/admin-recovery"
      })
  void somePagesAreForThoseWhoAreNotSignedIn(String path) {
    assertThat(browser().get(path).status()).isEqualTo(200);
    assertThat(signIn(given.member("alice")).get(path).path()).isEqualTo("/");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/", "/me", "/groups/abc", "/nowhere", "/images", "/login/anything"})
  void everythingElseNeedsASignIn(String path) {
    assertThat(browser().get(path).path()).isEqualTo("/login");
  }

  @Test
  void theAddressOfTheButtonForAnotherCodeIsNoPageOfItsOwn() {
    var alice = given.member("alice");

    assertThat(withPassword(alice).get("/login/email/resend").path()).isEqualTo("/login/email");
    assertThat(signIn(alice).get("/login/email/resend").status()).isEqualTo(200);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/admin-recovery", "/admin-recovery?token=secret"})
  void aLinkWithASecretIsNeitherKeptNorPassedOn(String link) {
    var page = browser().get(link);

    assertThat(page.status()).isEqualTo(200);
    assertThat(page.header("Cache-Control")).contains("no-store");
    assertThat(page.header("Referrer-Policy")).isEqualTo("no-referrer");
  }

  private static Page get(Browser browser, String path, String accept) {
    var request = browser.request(path).GET();
    if (accept != null) request.header("Accept", accept);
    return browser.send(request.build());
  }
}
