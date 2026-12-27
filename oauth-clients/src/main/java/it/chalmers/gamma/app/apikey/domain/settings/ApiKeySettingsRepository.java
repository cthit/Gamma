package it.chalmers.gamma.app.apikey.domain.settings;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;

public interface ApiKeySettingsRepository {
  ApiKeyDirectorySettings getDirectorySettings(ApiKeyId apiKeyId);

  int setDirectorySettings(ApiKeyId apiKeyId, ApiKeyDirectorySettings settings);

  ApiKeyProvisionSettings getProvisionSettings(ApiKeyId apiKeyId);

  int setProvisionSettings(ApiKeyId apiKeyId, ApiKeyProvisionSettings settings);

  class SuperGroupTypeNotFoundRuntimeException extends RuntimeException {}
}
