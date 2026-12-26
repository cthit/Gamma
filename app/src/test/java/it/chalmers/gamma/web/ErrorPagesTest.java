package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Import(ErrorPagesTest.BrokenPage.class)
class ErrorPagesTest extends GammaTest {

  private static final String BROKEN_PAGE = "/test/broken-page";

  @RestController
  static class BrokenPage {
    @GetMapping(BROKEN_PAGE)
    String fail() {
      throw new IllegalStateException("Test failure <example>");
    }
  }

  private static final String UNKNOWN_CLIENT =
      "/oauth2/authorize?response_type=code&client_id=nope&scope=openid";

  @Test
  void aPathNobodyKnowsIsLeftToTheWebClient() {
    var page = signIn(given.member("alice")).get("/nowhere");

    assertThat(page.status()).isEqualTo(200);
    assertThat(page.header("X-Gamma-Shell")).isEqualTo("page");
    assertThat(error(page)).isEmpty();
  }

  @Test
  void aPathNobodyKnowsIsNotFoundForWhoDoesNotWantAPage() {
    var answer = signIn(given.member("alice")).getJson("/nowhere");

    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.header("Content-Type")).isEqualTo("application/json");
    assertThat(answer.body())
        .isEqualTo("{\"status\":404,\"error\":\"Not Found\",\"message\":\"Not Found\"}");
  }

  @Test
  void someoneSignedOutIsSentToTheSignInFirst() {
    assertThat(browser().get("/nowhere").location()).isEqualTo("/login");
  }

  @Test
  void aMissingFileIsNeverAnsweredWithTheWebClient() {
    var page = browser().get("/assets/index-gone.js");

    assertThat(page.status()).isEqualTo(404);
    assertThat(error(page))
        .containsExactly(
            entry("status", "404"), entry("reason", "Not Found"), entry("kind", "not-found"));
  }

  @Test
  void aBadRequestIsAnErrorOfItsOwnKind() {
    assertThat(error(signIn(given.member("alice")).get(UNKNOWN_CLIENT)))
        .containsExactly(
            entry("status", "400"), entry("reason", "Bad Request"), entry("kind", "error"));
  }

  @Test
  void onlyAnAdminIsToldWhatWentWrong() {
    var admin = signIn(given.admin("root"));

    assertThat(error(admin.get(UNKNOWN_CLIENT)))
        .containsEntry("message", "[invalid_request] OAuth 2.0 Parameter: client_id");
    assertThat(admin.getJson(UNKNOWN_CLIENT).body())
        .isEqualTo(
            "{\"status\":400,\"error\":\"Bad Request\","
                + "\"message\":\"[invalid_request] OAuth 2.0 Parameter: client_id\"}");
    assertThat(browser().getJson(UNKNOWN_CLIENT).body())
        .isEqualTo("{\"status\":400,\"error\":\"Bad Request\",\"message\":\"Bad Request\"}");
  }

  @Test
  void aCrashShowsItsStackOnlyToAnAdmin() {
    var admin = signIn(given.admin("root")).get(BROKEN_PAGE);
    var member = signIn(given.member("alice")).get(BROKEN_PAGE);

    assertThat(admin.status()).isEqualTo(500);
    assertThat(error(admin).get("message")).contains("IllegalStateException", "\tat ");
    assertThat(member.status()).isEqualTo(500);
    assertThat(error(member))
        .containsExactly(
            entry("status", "500"),
            entry("reason", "Internal Server Error"),
            entry("kind", "error"));
    assertThat(member.body()).doesNotContain("IllegalStateException", "Test failure");
  }

  @Test
  void whatAnErrorSaysCannotBecomeMarkup() {
    var page = signIn(given.admin("root")).get(BROKEN_PAGE);

    assertThat(page.status()).isEqualTo(500);
    assertThat(error(page).get("message")).contains("Test failure &lt;example&gt;");
    assertThat(page.body()).doesNotContain("<example>");
  }

  private static Map<String, String> error(Page page) {
    var error = new LinkedHashMap<String, String>();
    var meta =
        Pattern.compile("<meta name=\"gamma-error-(\\w+)\" content=\"([^\"]*)\">")
            .matcher(page.body());
    while (meta.find()) error.put(meta.group(1), meta.group(2));
    return error;
  }
}
