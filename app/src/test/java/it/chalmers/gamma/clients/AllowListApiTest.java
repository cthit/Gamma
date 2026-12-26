package it.chalmers.gamma.clients;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@code /api/allow-list/v1}, which says who may register. */
class AllowListApiTest extends GammaTest {

  private Browser program;

  @BeforeEach
  void aProgramWithAKey() {
    this.program = with(given.apiKey("ALLOW_LIST"));
  }

  @Test
  void everyCidIsAllowed() {
    var answer = this.program.postJson("/api/allow-list/v1", "{\"cids\":[\"newone\",\"newtwo\"]}");

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body()).isEqualTo("{\"name\":\"ALLOW_LIST_ADDED_RESPONSE\",\"code\":200}");
    assertThat(allowed()).containsExactly("newone", "newtwo");
  }

  @Test
  void theCidsThatCannotBeAllowedAreAnswered() {
    given.member("alice");
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES('already',now())");

    var answer =
        this.program.postJson(
            "/api/allow-list/v1", "{\"cids\":[\"alice\",\"newone\",\"already\",\"Not a cid\"]}");

    assertThat(answer.status()).isEqualTo(206);
    assertThat(answer.body()).isEqualTo("[\"alice\",\"already\",\"Not a cid\"]");
    assertThat(allowed()).containsExactly("already", "newone");
  }

  @Test
  void anotherKeyAllowsNobody() {
    var answer =
        with(given.apiKey("INFO")).postJson("/api/allow-list/v1", "{\"cids\":[\"newone\"]}");

    assertThat(answer.status()).isEqualTo(206);
    assertThat(answer.body()).isEqualTo("[\"newone\"]");
    assertThat(allowed()).isEmpty();
  }

  private List<String> allowed() {
    return db.queryForList("SELECT cid FROM g_allow_list ORDER BY cid", String.class);
  }
}
