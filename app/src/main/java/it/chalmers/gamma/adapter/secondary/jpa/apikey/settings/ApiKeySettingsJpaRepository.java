package it.chalmers.gamma.adapter.secondary.jpa.apikey.settings;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface ApiKeySettingsJpaRepository extends JpaRepository<ApiKeySettingsEntity, UUID> {

  ApiKeySettingsEntity getApiKeySettingsEntityByApiKeyEntity_Id(UUID apiKeyId);

  /**
   * The version of an API key's settings, which locks them until the transaction ends. Empty when
   * there are none.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  @Query(
      value =
          "SELECT version FROM g_api_key_settings WHERE api_key_id = :apiKeyId FOR NO KEY UPDATE",
      nativeQuery = true)
  Optional<Integer> lockVersion(@Param("apiKeyId") UUID apiKeyId);

  /**
   * Removes the super group types from the settings of an API key. The database deletes the rest of
   * the settings with the key, but not these, which refer to the settings without a cascade.
   */
  @Modifying(flushAutomatically = true)
  @Query(
      value =
          "DELETE FROM g_api_key_to_super_group_type WHERE settings_id IN"
              + " (SELECT settings_id FROM g_api_key_settings WHERE api_key_id = :apiKeyId)",
      nativeQuery = true)
  void deleteSuperGroupTypesOfApiKey(@Param("apiKeyId") UUID apiKeyId);
}
