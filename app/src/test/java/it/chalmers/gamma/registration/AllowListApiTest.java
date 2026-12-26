package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Given.ApiKey;
import it.chalmers.gamma.testing.Page;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class AllowListApiTest extends RegistrationSteps {

  private static final String URI = "/api/allow-list/v1";

  @Test
  void aKeyAllowsCids() {
    var key = given.apiKey("ALLOW_LIST");

    var answer = allow(key, "newbie", "other");

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body()).isEqualTo("{\"name\":\"ALLOW_LIST_ADDED_RESPONSE\",\"code\":200}");
    assertThat(allowed()).containsExactly("newbie", "other");
  }

  @Test
  void theCidsThatWereNotAllowedAreAnsweredAndTheOthersAreAllowed() {
    given.member("alice");
    given.lockedMember("bruno");
    var key = given.apiKey("ALLOW_LIST");
    allow(key, "newbie");

    var answer = allow(key, "newbie", "Capital", "alice", "bruno", " spaced", "other", "other");

    assertThat(answer.status()).isEqualTo(206);
    assertThat(answer.body())
        .isEqualTo("[\"newbie\",\"Capital\",\"alice\",\"bruno\",\" spaced\",\"other\"]");
    assertThat(allowed()).containsExactly("newbie", "other");
  }

  @Test
  @Tag("known-issue")
  void theWrongKeyTypeCurrentlyReturnsPartialContentEvenThoughNobodyWasAdded() {
    var answer = allow(given.apiKey("INFO"), "newbie");

    assertThat(answer.status()).isEqualTo(206);
    assertThat(answer.body()).isEqualTo("[\"newbie\"]");
    assertThat(allowed()).isEmpty();
  }

  @Test
  @Tag("known-issue")
  void evenAnAllowListKeyCurrentlyCannotReadTheList() {
    var answer = with(given.apiKey("ALLOW_LIST")).getJson(URI);

    assertThat(answer.status()).isEqualTo(403);
  }

  @Test
  void anEmptyListIsValidButTheRequestMustBeAnObject() {
    var key = given.apiKey("ALLOW_LIST");

    assertThat(with(key).postJson(URI, "{\"cids\":[]}").status()).isEqualTo(200);
    assertThat(with(key).postJson(URI, "[\"newbie\"]").status()).isEqualTo(400);
    assertThat(allowed()).isEmpty();
  }

  @Test
  @Tag("known-issue")
  void aMissingCidsFieldCurrentlyReturnsAnInternalError() {
    var key = given.apiKey("ALLOW_LIST");

    assertThat(with(key).postJson(URI, "{}").status()).isEqualTo(500);
    assertThat(allowed()).isEmpty();
  }

  @Test
  void onlyJsonIsRead() {
    var request =
        with(given.apiKey("ALLOW_LIST"))
            .request(URI)
            .header("Content-Type", "text/plain")
            .POST(BodyPublishers.ofString("newbie"))
            .build();

    assertThat(browser().send(request).status()).isEqualTo(415);
  }

  private Page allow(ApiKey key, String... cids) {
    return with(key).postJson(URI, "{\"cids\":[\"" + String.join("\",\"", cids) + "\"]}");
  }

  private List<String> allowed() {
    return db.queryForList("SELECT cid FROM g_allow_list ORDER BY cid", String.class);
  }
}
