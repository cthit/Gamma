package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.net.http.HttpRequest.BodyPublishers;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Where someone ends up after a step of signing in. The step is the code of the app, which someone
 * who entered their password still has to give.
 */
class ReturnToPageTest extends SignInTest {

  private Person alice;
  private Browser browser;

  @BeforeEach
  void someoneMustEnterACode() {
    this.alice = memberWithTotp("alice");
    this.browser = withPassword(this.alice);
  }

  @Test
  void aPageIsReturnedToThroughEveryStep() {
    var nobody = browser();

    assertThat(nobody.get("/my-clients?tab=1").path()).isEqualTo("/login");
    assertThat(enterPassword(nobody, this.alice).path()).isEqualTo("/my-clients?tab=1");
    assertThat(nobody.get("/my-clients?tab=1").path()).isEqualTo("/login/totp");
    assertThat(enterTotp(nobody, totp(Given.TOTP_SECRET)).path()).isEqualTo("/my-clients?tab=1");

    assertThat(nobody.get("/my-clients?tab=1").status()).isEqualTo(200);
  }

  @Test
  void aCallReturnsToThePageItWasMadeFromThroughEveryStep() {
    var nobody = browser().on("/me/edit?a=1");

    String login = callNeedsStep(nobody);
    assertThat(login).matches("/login\\?return-to=[\\w-]{24}");
    assertThat(nobody.get(login).path()).isEqualTo("/login");
    enterPassword(nobody, this.alice);
    assertThat(nobody.get("/me/edit?a=1").path()).isEqualTo("/login/totp");

    assertThat(finish(nobody)).isEqualTo("/me/edit?a=1");
  }

  @Test
  void aCallIsRefusedWithAnErrorInsteadOfARedirect() {
    var call =
        this.browser.send(
            this.browser
                .rpcRequest("gamma.web.v1.MeService/GetMe", new byte[0], "application/proto")
                .build());
    var page = this.browser.get("/me");

    assertThat(call.status()).isEqualTo(401);
    assertThat(call.location()).isNull();
    assertThat(call.body())
        .contains("\"code\":\"unauthenticated\"")
        .contains("\"message\":\"Continue on another page\"");
    assertThat(page.status()).isEqualTo(302);
    assertThat(page.path()).isEqualTo("/login/totp");
  }

  @Test
  void thePageKeepsItsEncoding() {
    String page = "/users/%E6%97%A5%E6%9C%AC?q=%C3%A5%20%22";
    this.browser.on(page);

    this.browser.get(callNeedsStep(this.browser));

    assertThat(finish(this.browser)).isEqualTo(page);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://evil.example/",
        "//evil.example/",
        "/me/%2e%2e//evil.example/",
        "/rpc/gamma.web.v1.MeService/GetMe",
        "/%72pc/x",
        "/me/../rpc/x",
        ""
      })
  void onlyAPageOfGammaIsReturnedTo(String page) {
    this.browser.get("/groups");
    this.browser.on(page);

    this.browser.get(callNeedsStep(this.browser));

    assertThat(finish(this.browser)).isEqualTo("/");
  }

  @Test
  void aCallThatDoesNotSayItsPageReturnsHome() {
    this.browser.get("/groups");

    this.browser.get(callNeedsStep(this.browser));

    assertThat(finish(this.browser)).isEqualTo("/");
  }

  @Test
  void aCallDecidesOnlyOnceItsStepIsOpened() {
    this.browser.get("/groups");
    String step = callNeedsStep(this.browser.on("/me/edit"));
    assertThat(finish(this.browser)).isEqualTo("/groups");

    this.browser.get("/groups");
    assertThat(this.browser.get(step).path()).isEqualTo("/login/totp");
    assertThat(finish(this.browser)).isEqualTo("/me/edit");
  }

  @Test
  void aCallsWayBackIsUsedOnce() {
    String step = callNeedsStep(this.browser.on("/me/edit"));
    this.browser.get(step);
    this.browser.get("/groups");

    this.browser.get(step);

    assertThat(finish(this.browser)).isEqualTo("/");
  }

  @Test
  void aCallsWayBackIsForgottenAfterFiveMinutes() {
    String step = callNeedsStep(this.browser.on("/me/edit"));
    stored(this.browser).makeOlder(Duration.ofMinutes(5));

    this.browser.get(step);

    assertThat(finish(this.browser)).isEqualTo("/");
  }

  @Test
  void theLastFiveWaysBackAreKept() {
    this.browser.on("/me/edit");
    String first = callNeedsStep(this.browser);
    String second = callNeedsStep(this.browser);
    for (int i = 0; i < 4; i++) callNeedsStep(this.browser);

    this.browser.get(first);
    assertThat(finish(this.browser)).isEqualTo("/");

    this.browser.get(second);
    assertThat(finish(this.browser)).isEqualTo("/me/edit");
  }

  @Test
  void aForgedWayBackLeadsHome() {
    var other = withPassword(this.alice);
    String ofAnotherSession = callNeedsStep(other.on("/me/edit"));
    for (String step :
        List.of(
            "/login/totp?return-to=forged",
            "/login/totp?return-to=",
            "/login/totp?return-to=%2Fusers",
            ofAnotherSession)) {
      this.browser.get("/groups");

      assertThat(this.browser.get(step).path()).isEqualTo("/login/totp");

      assertThat(finish(this.browser)).isEqualTo("/");
    }
  }

  @Test
  void aStepKeepsItsOtherParameters() {
    var nobody = browser().on("/me/edit");
    String step = callNeedsStep(nobody).replace("?", "?authorizing&") + "&x=1";

    assertThat(nobody.get(step).path()).isEqualTo("/login?authorizing&x=1");

    assertThat(enterPassword(nobody, this.alice).path()).isEqualTo("/me/edit");
  }

  @Test
  void onlyOpeningAStepFollowsAWayBack() {
    var browser = signIn(this.alice);

    assertThat(browser.get("/users?return-to=x").status()).isEqualTo(200);
    assertThat(browser().get("/users?return-to=x").path()).isEqualTo("/login");
    this.browser.post("/login/totp?return-to=x", "code", totp(Given.TOTP_SECRET));
    assertThat(this.browser.isSignedIn()).isTrue();
  }

  @Test
  void onlyPagesThatSomeoneOpenedAreReturnedTo() {
    this.browser.get("/groups");

    this.browser.get("/favicon.ico");
    this.browser.get("/apple-touch-icon-precomposed.png");
    this.browser.send(this.browser.request("/me").header("Sec-Fetch-Dest", "image").GET().build());
    this.browser.send(this.browser.request("/rpc/x/y").GET().build());
    this.browser.send(this.browser.request("/%72pc/x/y").GET().build());
    this.browser.post("/me/edit");

    assertThat(finish(this.browser)).isEqualTo("/groups");
  }

  @Test
  void aPageOpenedByABrowserIsReturnedTo() {
    this.browser.send(
        this.browser.request("/groups").header("Sec-Fetch-Dest", "document").GET().build());

    assertThat(finish(this.browser)).isEqualTo("/groups");
    assertThat(stored(this.browser).text()).doesNotContainIgnoringCase("Sec-Fetch-Dest");
  }

  @Test
  void behindAProxyThePagesHaveTheirPublicAddress() {
    var nobody =
        browser()
            .with("X-Forwarded-Proto", "https")
            .with("X-Forwarded-Host", "auth.example.org")
            .with("X-Forwarded-Port", "443");
    nobody.get("/groups?a=1");
    var opened = enterPassword(nobody, this.alice);

    nobody.get(callNeedsStep(nobody.on("/me/edit?a=1")));
    var called = enterTotp(nobody, totp(Given.TOTP_SECRET));

    assertThat(opened.location()).isEqualTo("https://auth.example.org/groups?a=1");
    assertThat(called.location()).isEqualTo("https://auth.example.org/me/edit?a=1");
  }

  @Test
  void aStepThatWasOpenedTooEarlyStillTakesItsForm() {
    var nobody = browser();

    assertThat(nobody.get("/login/totp").path()).isEqualTo("/login");
    assertThat(nobody.post("/login/totp", "code", "123456").path()).isEqualTo("/login/totp?error");

    assertThat(enterPassword(nobody, this.alice).path()).isEqualTo("/login/totp");
    assertThat(nobody.get("/login/totp").status()).isEqualTo(200);
    assertThat(enterTotp(nobody, totp(Given.TOTP_SECRET)).path()).isEqualTo("/");
  }

  @Test
  void anEncodedPathOfACallIsNeverAPage() {
    var get = this.browser.get("/%72pc/gamma.web.v1.MeService/GetMe");
    var post =
        this.browser.send(
            this.browser
                .request("/%72pc/gamma.web.v1.MeService/GetMe")
                .header("Connect-Protocol-Version", "1")
                .header("Origin", Browser.ORIGIN)
                .header("Sec-Fetch-Site", "same-origin")
                .header("X-CSRF-TOKEN", this.browser.csrf())
                .POST(BodyPublishers.noBody())
                .build());

    assertThat(get.status()).isEqualTo(405);
    assertThat(post.status()).isEqualTo(404);
    assertThat(Stream.of(get, post).map(page -> page.location())).containsOnlyNulls();
  }

  /** Makes a call that needs a step first. Returns the address of the step. */
  private String callNeedsStep(Browser browser) {
    var me = browser.rpc(MeServiceRpc.class);
    return refused(() -> me.getMe(GetMeRequest.getDefaultInstance())).location();
  }

  private String finish(Browser browser) {
    forgetUsedTotpCodes(this.alice);
    return enterTotp(browser, totp(Given.TOTP_SECRET)).path();
  }
}
