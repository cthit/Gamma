package it.chalmers.gamma.adapter.secondary.jpa.apikey.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyAccountScaffoldSettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyInfoSettings;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * An api key's settings are only ever changed, never created, by a save: they are created with the
 * key. Settings that are gone went with their key, which was deleted after the admin loaded them,
 * so the save is stale, also when the settings were loaded at version 0, which they have until they
 * are first saved.
 */
class ApiKeySettingsRepositoryTest {

  private final UUID apiKey = UUID.randomUUID();
  private final List<String> events = new ArrayList<>();

  @Test
  void infoSettingsOfAKeyDeletedMeanwhileAreStale() {
    assertThrows(
        StaleDomainObjectException.class,
        () ->
            adapter()
                .setInfoSettings(new ApiKeyId(this.apiKey), new ApiKeyInfoSettings(0, List.of())));
    assertEquals(List.of("lock"), this.events);
  }

  @Test
  void accountScaffoldSettingsOfAKeyDeletedMeanwhileAreStale() {
    assertThrows(
        StaleDomainObjectException.class,
        () ->
            adapter()
                .setAccountScaffoldSettings(
                    new ApiKeyId(this.apiKey), new ApiKeyAccountScaffoldSettings(0, List.of())));
    assertEquals(List.of("lock"), this.events);
  }

  private ApiKeySettingsRepositoryAdapter adapter() {
    ApiKeySettingsJpaRepository settings =
        (ApiKeySettingsJpaRepository)
            Proxy.newProxyInstance(
                ApiKeySettingsJpaRepository.class.getClassLoader(),
                new Class<?>[] {ApiKeySettingsJpaRepository.class},
                (proxy, method, args) ->
                    switch (method.getName()) {
                      case "lockVersion" -> {
                        assertEquals(this.apiKey, args[0]);
                        this.events.add("lock");
                        // There are no settings of the key any more.
                        yield Optional.empty();
                      }
                      default -> throw new AssertionError(method.getName());
                    });
    return new ApiKeySettingsRepositoryAdapter(null, settings, null, null);
  }
}
