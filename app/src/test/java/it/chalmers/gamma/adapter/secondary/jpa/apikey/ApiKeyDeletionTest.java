package it.chalmers.gamma.adapter.secondary.jpa.apikey;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.chalmers.gamma.adapter.secondary.jpa.apikey.settings.ApiKeySettingsJpaRepository;
import it.chalmers.gamma.adapter.secondary.jpa.client.apikey.ClientApiKeyJpaRepository;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ApiKeyDeletionTest {

  private final List<String> calls = new ArrayList<>();

  @Test
  void anApiKeyIsDeletedWithTheSuperGroupTypesOfItsSettings() throws Exception {
    UUID id = UUID.randomUUID();
    ApiKeyRepositoryAdapter apiKeys =
        new ApiKeyRepositoryAdapter(
            fake(ApiKeyJpaRepository.class),
            null,
            // Not the key of a client.
            fake(ClientApiKeyJpaRepository.class),
            fake(ApiKeySettingsJpaRepository.class));

    apiKeys.delete(new ApiKeyId(id));

    // The database deletes the settings with the key, but refuses to while they name a type.
    assertEquals(
        List.of("getByApiKey_Id " + id, "deleteSuperGroupTypesOfApiKey " + id, "deleteById " + id),
        this.calls);
  }

  /** A repository that notes each call with its argument, and answers null. */
  private <T> T fake(Class<T> type) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> {
              this.calls.add(method.getName() + " " + args[0]);
              return null;
            }));
  }
}
