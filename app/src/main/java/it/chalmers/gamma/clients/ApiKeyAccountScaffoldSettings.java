package it.chalmers.gamma.clients;

import it.chalmers.gamma.groups.SuperGroupType;
import java.util.List;

public record ApiKeyAccountScaffoldSettings(int version, List<Row> superGroupTypes) {
  public ApiKeyAccountScaffoldSettings {
    superGroupTypes = List.copyOf(superGroupTypes);
  }

  public record Row(SuperGroupType type, boolean requiresManaged) {}
}
