package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Every document, from whichever part of Gamma it comes, has the headers that protect it. */
class PageHeadersTest extends GammaTest {

  private static final String POLICY =
      "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; font-src 'self';"
          + " connect-src 'self'; manifest-src 'self'; base-uri 'none'; frame-ancestors 'none';"
          + " require-trusted-types-for 'script'; trusted-types 'none'";

  @ParameterizedTest
  @CsvSource({
    "/login, 200",
    "/privacy, 200",
    "/assets/index-gone.js, 404",
    "/img/gone.svg, 404",
    "/images/nope, 404",
    "/images/user/avatar/not-a-uuid, 400",
    "/oauth2/authorize?response_type=code&client_id=nope&scope=openid, 400",
    "/login;jsessionid=x, 400",
    "/login/%2e%2e/privacy, 400"
  })
  void everyPageAndErrorPageHasThePolicyOnce(String path, int status) {
    var page = browser().get(path);

    assertThat(page.status()).isEqualTo(status);
    assertIsProtectedPage(page);
  }

  @Test
  void anErrorPageOfTheApiHasThePolicyOnce() {
    var page = with(given.apiKey("INFO")).get("/api/info/v1/nope");

    assertThat(page.status()).isEqualTo(404);
    assertIsProtectedPage(page);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"/images?x", "/images?x=1", "/imagesfoo", "/images", "/images/", "/images/?x"})
  void aPathThatOnlyLooksLikeAnImageNeedsASignIn(String path) {
    var page = browser().get(path);

    assertThat(page.status()).isEqualTo(302);
    assertThat(page.location()).isEqualTo("/login");
    assertThat(page.headers().allValues("Content-Security-Policy")).containsExactly(POLICY);
    assertThat(page.body()).isEmpty();
  }

  @Test
  void anRpcHasThePolicyToo() {
    var alice = signIn(given.member("alice"));

    var answer =
        alice.send(
            alice
                .rpcRequest("gamma.web.v1.MeService/GetMe", new byte[0], "application/proto")
                .build());

    assertThat(answer.headers().allValues("Content-Security-Policy")).containsExactly(POLICY);
    assertThat(answer.headers().allValues("X-Content-Type-Options")).containsExactly("nosniff");
    assertThat(answer.headers().allValues("X-Frame-Options")).containsExactly("DENY");
  }

  @Test
  void theSessionCookieIsHiddenFromScriptsAndOtherSites() {
    var page = browser().get("/");

    assertThat(page.location()).isEqualTo("/login");
    assertThat(page.headers().allValues("Set-Cookie"))
        .singleElement()
        .asString()
        .startsWith("gamma=")
        .contains("; Max-Age=2628000;", "; Path=/;", "; Secure", "; HttpOnly", "; SameSite=LAX")
        .doesNotContain("Domain");
  }

  @Test
  void aParameterThatCannotBeStoredIsRefusedBeforeAnyoneReadsIt() {
    given.member("alice");

    var refused = browser().post("/login", "username", "a\0b", "password", "x");
    var emoji = browser().post("/login", "username", "räksmörgås 🐟", "password", "x");

    assertThat(refused.status()).isEqualTo(400);
    assertIsProtectedPage(refused);
    assertThat(emoji.location()).isEqualTo("/login?error");
  }

  private static void assertIsProtectedPage(Page page) {
    assertThat(page.header("Content-Type")).startsWith("text/html");
    assertThat(page.header("X-Gamma-Shell")).isEqualTo("page");
    assertThat(page.headers().allValues("Content-Security-Policy")).containsExactly(POLICY);
    assertThat(page.headers().allValues("X-Content-Type-Options")).containsExactly("nosniff");
    assertThat(page.headers().allValues("X-Frame-Options")).containsExactly("DENY");
    assertThat(page.headers().allValues("Cache-Control")).containsExactly("no-store");
  }
}
