package it.chalmers.gamma.clients;

import java.util.List;

public record ApiKeyInfoSettings(int version, List<String> superGroupTypes) {
  public ApiKeyInfoSettings {
    superGroupTypes = List.copyOf(superGroupTypes);
  }
}
