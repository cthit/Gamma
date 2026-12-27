package it.chalmers.gamma.app.apikey;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.apikey.domain.ApiKey;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyRepository;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.apikey.domain.ApiKeyToken;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientOwnerOfficial;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class ApiKeyFacade {

  private final AccessGuard accessGuard;
  private final ApiKeyRepository apiKeyRepository;
  private final ClientRepository clientRepository;
  private final PasswordEncoder passwordEncoder;

  public ApiKeyFacade(
      AccessGuard accessGuard,
      ApiKeyRepository apiKeyRepository,
      ClientRepository clientRepository,
      PasswordEncoder passwordEncoder) {
    this.accessGuard = accessGuard;
    this.apiKeyRepository = apiKeyRepository;
    this.clientRepository = clientRepository;
    this.passwordEncoder = passwordEncoder;
  }

  public record CreatedApiKey(ApiKeyDTO apiKey, String token) {}

  @Transactional
  public CreatedApiKey create(NewApiKey newApiKey) {
    this.accessGuard.requireEither(isAdmin(), isLocalRunner());

    Set<ApiKeyScope> scopes = Set.copyOf(newApiKey.scopes());
    if (scopes.isEmpty()) {
      throw new IllegalArgumentException("At least one scope must be selected");
    }
    if (scopes.contains(ApiKeyScope.CLIENTS_SELF)) {
      throw new IllegalArgumentException(
          "Cannot create an api key with clients:self without creating a client at the same time");
    }

    ApiKeyId apiKeyId = ApiKeyId.generate();
    ApiKeyToken.GeneratedApiKeyToken generated = ApiKeyToken.generate(passwordEncoder::encode);
    ApiKey apiKey =
        new ApiKey(
            apiKeyId,
            new PrettyName(newApiKey.prettyName()),
            new Text(newApiKey.svDescription(), newApiKey.enDescription()),
            scopes,
            newApiKey.restrictSuperGroupTypes(),
            generated.apiKeyToken());

    apiKeyRepository.create(apiKey);

    return new CreatedApiKey(dto(apiKey, true), generated.rawToken());
  }

  @Transactional
  public int setScopes(UUID apiKeyId, int version, Set<ApiKeyScope> scopes) {
    this.accessGuard.require(isAdmin());

    ApiKeyId id = new ApiKeyId(apiKeyId);
    ApiKey existing = this.apiKeyRepository.getById(id).orElseThrow(IllegalArgumentException::new);

    Set<ApiKeyScope> next = Set.copyOf(scopes);
    if (next.isEmpty()) {
      throw new IllegalArgumentException("At least one scope must be selected");
    }

    if (existing.isClientKey()) {
      Optional<Client> client = this.clientRepository.getByApiKey(existing);
      if (client.isEmpty() || !(client.get().owner() instanceof ClientOwnerOfficial)) {
        throw new IllegalStateException("Scopes of user-owned client keys cannot be modified");
      }
      if (!next.contains(ApiKeyScope.CLIENTS_SELF)) {
        throw new IllegalArgumentException("Client API keys must retain clients:self");
      }
    } else if (next.contains(ApiKeyScope.CLIENTS_SELF)) {
      throw new IllegalArgumentException("Cannot add clients:self to a standalone API key");
    }

    return this.apiKeyRepository.setScopes(id, version, next);
  }

  public void delete(UUID apiKeyId) throws ApiKeyNotFoundException {
    this.accessGuard.require(isAdmin());

    try {
      apiKeyRepository.delete(new ApiKeyId(apiKeyId));
    } catch (ApiKeyRepository.ApiKeyNotFoundException e) {
      throw new ApiKeyNotFoundException();
    }
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Optional<ApiKeyDTO> getById(UUID apiKeyId) {
    ApiKeyId id = new ApiKeyId(apiKeyId);

    this.accessGuard.requireEither(isAdmin(), ownerOfClientApi(id));

    return this.apiKeyRepository.getById(id).map(key -> dto(key, canEditScopes(key)));
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public List<ApiKeyDTO> getAll() {
    this.accessGuard.requireEither(isAdmin(), isLocalRunner());

    return this.apiKeyRepository.getAll().stream()
        .map(key -> dto(key, canEditScopes(key)))
        .toList();
  }

  public String resetApiKey(UUID apiKeyId) {
    ApiKeyId id = new ApiKeyId(apiKeyId);

    this.accessGuard.requireEither(isAdmin(), ownerOfClientApi(id));

    ApiKeyToken.GeneratedApiKeyToken generated = ApiKeyToken.generate(passwordEncoder::encode);
    this.apiKeyRepository.setNewGeneratedToken(id, generated.apiKeyToken());

    return generated.rawToken();
  }

  private boolean canEditScopes(ApiKey key) {
    if (!key.isClientKey()) {
      return true;
    }
    return this.clientRepository
        .getByApiKey(key)
        .map(client -> client.owner() instanceof ClientOwnerOfficial)
        .orElse(false);
  }

  private static ApiKeyDTO dto(ApiKey apiKey, boolean canEditScopes) {
    List<String> scopeNames =
        apiKey.scopes().stream()
            .sorted(Comparator.comparingInt(Enum::ordinal))
            .map(ApiKeyScope::value)
            .toList();
    return new ApiKeyDTO(
        apiKey.id().value(),
        apiKey.version(),
        apiKey.prettyName().value(),
        apiKey.description().sv().value(),
        apiKey.description().en().value(),
        scopeNames,
        apiKey.restrictSuperGroupTypes(),
        canEditScopes);
  }

  public record NewApiKey(
      String prettyName,
      String svDescription,
      String enDescription,
      Set<ApiKeyScope> scopes,
      boolean restrictSuperGroupTypes) {}

  public record ApiKeyDTO(
      UUID id,
      int version,
      String prettyName,
      String svDescription,
      String enDescription,
      List<String> scopes,
      boolean restrictSuperGroupTypes,
      boolean canEditScopes) {
    public ApiKeyDTO(ApiKey apiKey) {
      this(
          apiKey.id().value(),
          apiKey.version(),
          apiKey.prettyName().value(),
          apiKey.description().sv().value(),
          apiKey.description().en().value(),
          apiKey.scopes().stream()
              .sorted(Comparator.comparingInt(Enum::ordinal))
              .map(ApiKeyScope::value)
              .toList(),
          apiKey.restrictSuperGroupTypes(),
          !apiKey.isClientKey());
    }

    public Set<ApiKeyScope> scopeSet() {
      return scopes.stream()
          .map(ApiKeyScope::fromValue)
          .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
  }

  public static class ApiKeyNotFoundException extends Exception {}
}
