package it.chalmers.gamma.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.testing.GammaTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

class MockClientsTest extends GammaTest {
  @Autowired private MockClients mocks;

  @Test
  void aSingleExistingKeyPreventsCreationOfAllMockKeys() {
    var existing = given.apiKey("INFO");

    mocks.createKeys();

    assertThat(db.queryForList("SELECT api_key_id FROM g_api_key", UUID.class))
        .containsExactly(existing.uuid());
  }

  @Test
  void retryingAfterAKeyConflictCreatesAllClientsWithTheirKeys() {
    var existing = given.apiKey("INFO");
    var first = client("Wiki", UUID.randomUUID());
    var second = client("Calendar", existing.uuid());

    assertThatThrownBy(() -> mocks.create(List.of(first, second)))
        .isInstanceOf(DuplicateKeyException.class);
    assertThat(count("g_client")).isZero();
    assertThat(count("g_api_key")).isOne();

    var corrected = client("Calendar", UUID.randomUUID());
    mocks.create(List.of(first, corrected));
    assertThat(count("g_client")).isEqualTo(2);
    for (var client : List.of(first, corrected)) {
      assertThat(
              count(
                  "g_client_api_key WHERE client_uid=? AND api_key_id=?",
                  client.id(),
                  client.apiKey().id()))
          .isOne();
    }
  }

  private static MockData.Client client(String name, UUID keyId) {
    return new MockData.Client(
        UUID.randomUUID(),
        name,
        "secret",
        "https://example.test/ok",
        name,
        Text.EMPTY,
        false,
        null,
        new MockData.ApiKey(keyId, "local-fixture"),
        List.of());
  }
}
