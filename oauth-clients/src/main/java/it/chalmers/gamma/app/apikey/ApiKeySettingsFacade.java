package it.chalmers.gamma.app.apikey;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.isSpecificApi;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyDirectorySettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyProvisionSettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeySettingsRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class ApiKeySettingsFacade {

  private final AccessGuard accessGuard;
  private final ApiKeySettingsRepository apiKeySettingsRepository;

  public ApiKeySettingsFacade(
      AccessGuard accessGuard, ApiKeySettingsRepository apiKeySettingsRepository) {
    this.accessGuard = accessGuard;
    this.apiKeySettingsRepository = apiKeySettingsRepository;
  }

  public record ApiKeyDirectorySettingsDTO(
      int version, boolean restrictSuperGroupTypes, List<String> superGroupTypes) {}

  public ApiKeyDirectorySettingsDTO getDirectorySettings(UUID apiKeyId) {
    ApiKeyId id = new ApiKeyId(apiKeyId);

    accessGuard.requireEither(isAdmin(), isSpecificApi(id));

    ApiKeyDirectorySettings settings = this.apiKeySettingsRepository.getDirectorySettings(id);

    return new ApiKeyDirectorySettingsDTO(
        settings.version(),
        settings.restrictSuperGroupTypes(),
        settings.superGroupTypes().stream().map(SuperGroupType::value).toList());
  }

  public int setDirectorySettings(UUID apiKeyId, ApiKeyDirectorySettingsDTO settings) {
    accessGuard.require(isAdmin());

    return this.apiKeySettingsRepository.setDirectorySettings(
        new ApiKeyId(apiKeyId),
        new ApiKeyDirectorySettings(
            settings.version(),
            settings.restrictSuperGroupTypes(),
            settings.superGroupTypes().stream().map(ApiKeySettingsFacade::type).toList()));
  }

  public record ProvisionTypeDTO(String type, boolean requiresManaged) {}

  public record ApiKeyProvisionSettingsDTO(int version, List<ProvisionTypeDTO> superGroupTypes) {}

  public ApiKeyProvisionSettingsDTO getProvisionSettings(UUID apiKeyId) {
    ApiKeyId id = new ApiKeyId(apiKeyId);

    accessGuard.requireEither(isAdmin(), isSpecificApi(id));

    ApiKeyProvisionSettings settings = this.apiKeySettingsRepository.getProvisionSettings(id);

    return new ApiKeyProvisionSettingsDTO(
        settings.version(),
        settings.superGroupTypes().stream()
            .map(row -> new ProvisionTypeDTO(row.type().value(), row.requiresManaged()))
            .toList());
  }

  public int setProvisionSettings(UUID apiKeyId, ApiKeyProvisionSettingsDTO settings) {
    accessGuard.require(isAdmin());

    return this.apiKeySettingsRepository.setProvisionSettings(
        new ApiKeyId(apiKeyId),
        new ApiKeyProvisionSettings(
            settings.version(),
            settings.superGroupTypes().stream()
                .map(
                    row -> new ApiKeyProvisionSettings.Row(type(row.type()), row.requiresManaged()))
                .toList()));
  }

  private static SuperGroupType type(String name) {
    try {
      return new SuperGroupType(name);
    } catch (IllegalArgumentException malformed) {
      throw new ApiKeySettingsRepository.SuperGroupTypeNotFoundRuntimeException();
    }
  }
}
