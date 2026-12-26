package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import java.net.URI;
import java.net.http.HttpRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Only Gamma's own pages may call the RPCs, whoever is signed in. */
class RpcOriginTest extends GammaTest {

  private static final String GET_SESSION = "gamma.web.v1.SessionService/GetSession";

  @Test
  void gammasOwnPagesGetAnAnswerThatOtherSitesCannotEmbed() {
    var alice = signIn(given.member("alice"));

    var answer = alice.send(call(alice).build());

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.header("Cross-Origin-Resource-Policy")).isEqualTo("same-origin");
  }

  @ParameterizedTest
  @CsvSource({
    "https://evil.example, cross-site",
    "https://evil.example, same-origin",
    "https://localhost:8081, same-origin",
    "http://localhost:8443, same-origin",
    "http://localhost, same-origin",
    "null, same-origin",
    "http://localhost:8081, same-site",
    "http://localhost:8081, none",
    "http://localhost:8081, cross-site"
  })
  void aCallFromAnywhereElseIsTurnedAway(String origin, String fetchSite) {
    var alice = signIn(given.member("alice"));

    var answer =
        alice.send(
            call(alice).setHeader("Origin", origin).setHeader("Sec-Fetch-Site", fetchSite).build());

    assertTurnedAway(answer);
  }

  @ParameterizedTest
  @ValueSource(strings = {"Origin", "Sec-Fetch-Site"})
  void aCallThatDoesNotSayWhereItIsFromIsTurnedAway(String missing) {
    var alice = signIn(given.member("alice"));

    assertTurnedAway(alice.send(without(missing, call(alice).build())));
  }

  @Test
  void aCallNeedsTheConnectHeader() {
    var alice = signIn(given.member("alice"));

    var missing = alice.send(without("Connect-Protocol-Version", call(alice).build()));
    var other = alice.send(call(alice).setHeader("Connect-Protocol-Version", "2").build());

    for (var answer : new Page[] {missing, other}) {
      assertThat(answer.status()).isEqualTo(400);
      assertThat(answer.body())
          .isEqualTo(
              "{\"code\":\"invalid_argument\",\"message\":\"Connect-Protocol-Version must be 1\"}");
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"GET", "PUT", "OPTIONS", "DELETE"})
  void callsAreOnlyPosts(String method) {
    var alice = signIn(given.member("alice"));

    var answer =
        alice.send(call(alice).method(method, HttpRequest.BodyPublishers.noBody()).build());

    assertThat(answer.status()).isEqualTo(405);
    assertThat(answer.header("Allow")).isEqualTo("POST");
    assertThat(answer.header("Cache-Control")).isEqualTo("no-store");
    assertThat(answer.header("Access-Control-Allow-Origin")).isNull();
    assertThat(answer.body())
        .isEqualTo("{\"code\":\"unimplemented\",\"message\":\"Calls must be POST\"}");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/%72pc/gamma.web.v1.SessionService/GetSession",
        "/rp%63/gamma.web.v1.SessionService/GetSession",
        "/rpc/gamma.web.v1.SessionService/Get%53ession",
        "/rpc;x=y/gamma.web.v1.SessionService/GetSession",
        "/rpc//gamma.web.v1.SessionService/GetSession",
        "/x/../rpc/gamma.web.v1.SessionService/GetSession"
      })
  void aPathWrittenInAnotherWayIsCheckedTheSameAndNeverServed(String path) {
    var alice = signIn(given.member("alice"));
    var call = call(alice).uri(URI.create(alice.request(path).build().uri().toString()));

    var fromGamma = alice.send(call.build());
    var fromElsewhere =
        alice.send(
            call.setHeader("Origin", "https://evil.example")
                .setHeader("Sec-Fetch-Site", "cross-site")
                .build());

    assertThat(fromGamma.status()).isEqualTo(404);
    assertThat(fromGamma.body())
        .isEqualTo("{\"code\":\"unimplemented\",\"message\":\"No such method\"}");
    assertTurnedAway(fromElsewhere);
  }

  @Test
  void aLinkOnAnotherSiteStillOpensGamma() {
    var browser = browser();

    var answer =
        browser.send(
            browser
                .request("/login")
                .header("Accept", "text/html")
                .header("Sec-Fetch-Site", "cross-site")
                .build());

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.header("X-Gamma-Shell")).isEqualTo("page");
  }

  private static void assertTurnedAway(Page answer) {
    assertThat(answer.status()).isEqualTo(403);
    assertThat(answer.header("Cross-Origin-Resource-Policy")).isEqualTo("same-origin");
    assertThat(answer.header("Access-Control-Allow-Origin")).isNull();
    assertThat(answer.body())
        .isEqualTo(
            "{\"code\":\"permission_denied\",\"message\":\"Calls must come from Gamma itself\"}");
  }

  private static HttpRequest.Builder call(Browser browser) {
    return browser.rpcRequest(GET_SESSION, new byte[0], "application/proto");
  }

  private static HttpRequest without(String header, HttpRequest request) {
    return HttpRequest.newBuilder(request, (name, value) -> !name.equalsIgnoreCase(header)).build();
  }
}
