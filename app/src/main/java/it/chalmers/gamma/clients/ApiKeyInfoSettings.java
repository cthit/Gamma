package it.chalmers.gamma.clients;

import it.chalmers.gamma.groups.SuperGroupType;
import java.util.List;

public record ApiKeyInfoSettings(int version, List<SuperGroupType> superGroupTypes) {
  public ApiKeyInfoSettings {
    superGroupTypes = List.copyOf(superGroupTypes);
  }
}
