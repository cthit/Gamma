package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.UserId;
import java.util.List;
import java.util.Optional;

public interface ApiKeyRepository {

  void create(ApiKey apiKey) throws ApiKeyAlreadyExistRuntimeException;

  void delete(ApiKeyId apiKeyId) throws ApiKeyNotFoundException;

  List<ApiKey> getAll();

  Optional<ApiKey> getById(ApiKeyId apiKeyId);

  boolean isOwnedBy(ApiKeyId apiKeyId, UserId user);

  void setNewGeneratedToken(ApiKeyId apiKeyId, ApiKeyToken apiKeyToken);

  class ApiKeyNotFoundException extends Exception {}

  class ApiKeyAlreadyExistRuntimeException extends RuntimeException {}
}
