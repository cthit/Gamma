package it.chalmers.gamma.app.apikey.domain.settings;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;

public interface ApiKeySettingsRepository {
  void createEmptyAccountScaffoldSettings(ApiKeyId apiKeyId);

  void createEmptyInfoSettings(ApiKeyId apiKeyId);

  ApiKeyAccountScaffoldSettings getAccountScaffoldSettings(ApiKeyId apiKeyId);

  ApiKeyInfoSettings getInfoSettings(ApiKeyId apiKeyId);

  /**
   * Saves the settings, if they are still at the version they were changed from.
   *
   * @return their new version
   */
  int setAccountScaffoldSettings(ApiKeyId apiKeyId, ApiKeyAccountScaffoldSettings settings);

  /** Like {@link #setAccountScaffoldSettings}. */
  int setInfoSettings(ApiKeyId apiKeyId, ApiKeyInfoSettings settings);
}
