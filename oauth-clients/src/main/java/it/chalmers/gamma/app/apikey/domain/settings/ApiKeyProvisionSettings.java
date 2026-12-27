package it.chalmers.gamma.app.apikey.domain.settings;

import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import java.util.List;

public record ApiKeyProvisionSettings(int version, List<Row> superGroupTypes) {
  public ApiKeyProvisionSettings {
    superGroupTypes = List.copyOf(superGroupTypes);
  }

  public record Row(SuperGroupType type, boolean requiresManaged) {}
}
