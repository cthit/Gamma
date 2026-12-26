package it.chalmers.gamma.clients;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ClientUid;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Whatever is logged by mistake, a secret of a client or an API key is not in it. */
class SecretsInTextTest {

  @Test
  void aNewClientAndItsKeyDoNotShowTheirSecrets() {
    var key = new ApiKeys.Credentials(new ApiKeyId(UUID.randomUUID()), "token-of-the-key");
    var created =
        new Clients.Created(new ClientUid(UUID.randomUUID()), "secret-of-the-client", key);

    assertThat(key.toString()).contains(key.id().toString()).doesNotContain("token-of-the-key");
    assertThat(created.toString())
        .contains(created.client().toString())
        .doesNotContain("secret-of-the-client", "token-of-the-key");
  }
}
