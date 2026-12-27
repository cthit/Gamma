package it.chalmers.gamma.app.apikey.domain.settings;

import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import java.util.List;

public record ApiKeyDirectorySettings(
    int version, boolean restrictSuperGroupTypes, List<SuperGroupType> superGroupTypes) {
  public ApiKeyDirectorySettings {
    superGroupTypes = List.copyOf(superGroupTypes);
  }
}
