package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import java.util.List;
import java.util.Optional;

public interface ApiKeyRepository {

  void create(ApiKey apiKey) throws ApiKeyAlreadyExistRuntimeException;

  void delete(ApiKeyId apiKeyId) throws ApiKeyNotFoundException;

  List<ApiKey> getAll();

  Optional<ApiKey> getById(ApiKeyId apiKeyId);

  void setNewGeneratedToken(ApiKeyId apiKeyId, ApiKeyToken apiKeyToken);

  class ApiKeyNotFoundException extends Exception {}

  class ApiKeyAlreadyExistRuntimeException extends RuntimeException {}
}
