package it.chalmers.gamma.app.apikey.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface ApiKeyRepository {

  void create(ApiKey apiKey) throws ApiKeyAlreadyExistRuntimeException;

  void delete(ApiKeyId apiKeyId) throws ApiKeyNotFoundException;

  List<ApiKey> getAll();

  Optional<ApiKey> getById(ApiKeyId apiKeyId);

  int setScopes(ApiKeyId apiKeyId, int version, Set<ApiKeyScope> scopes);

  void setNewGeneratedToken(ApiKeyId apiKeyId, ApiKeyToken apiKeyToken);

  class ApiKeyNotFoundException extends Exception {}

  class ApiKeyAlreadyExistRuntimeException extends RuntimeException {}
}
