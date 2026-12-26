package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** What the web client and other programs are told when a page fails. */
class ErrorPagesTest extends GammaTest {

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
    String crash = "/images/group/avatar/" + UUID.randomUUID();

    var admin = signIn(given.admin("root")).get(crash);
    var member = signIn(given.member("alice")).get(crash);

    assertThat(admin.status()).isEqualTo(500);
    assertThat(error(admin).get("message")).contains("NoSuchElementException", "\tat ");
    assertThat(member.status()).isEqualTo(500);
    assertThat(error(member))
        .containsExactly(
            entry("status", "500"),
            entry("reason", "Internal Server Error"),
            entry("kind", "error"));
    assertThat(member.body()).doesNotContain("NoSuchElementException");
  }

  @Test
  void whatAnErrorSaysCannotBecomeMarkup() {
    var alice = given.member("alice");
    db.update(
        "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,created_at,updated_at) VALUES(?,'broken',now(),now())",
        alice.uuid());

    var page = signIn(given.admin("root")).get("/images/user/avatar/" + alice.id());

    assertThat(page.status()).isEqualTo(500);
    assertThat(error(page).get("message")).contains("\tat ").doesNotContain("<");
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
