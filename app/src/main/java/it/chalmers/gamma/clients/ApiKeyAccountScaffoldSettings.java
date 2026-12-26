package it.chalmers.gamma.clients;

import java.util.List;

public record ApiKeyAccountScaffoldSettings(int version, List<Row> superGroupTypes) {
  public ApiKeyAccountScaffoldSettings {
    superGroupTypes = List.copyOf(superGroupTypes);
  }

  public record Row(String type, boolean requiresManaged) {}
}
