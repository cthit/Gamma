package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;

public interface ApiKeySettingsRepository {
  void createEmptyAccountScaffoldSettings(ApiKeyId apiKeyId);

  void createEmptyInfoSettings(ApiKeyId apiKeyId);

  ApiKeyAccountScaffoldSettings getAccountScaffoldSettings(ApiKeyId apiKeyId);

  ApiKeyInfoSettings getInfoSettings(ApiKeyId apiKeyId);

  int setAccountScaffoldSettings(ApiKeyId apiKeyId, ApiKeyAccountScaffoldSettings settings);

  int setInfoSettings(ApiKeyId apiKeyId, ApiKeyInfoSettings settings);

  class SuperGroupTypeNotFoundRuntimeException extends RuntimeException {}
}
