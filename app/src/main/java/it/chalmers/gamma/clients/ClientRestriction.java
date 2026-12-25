package it.chalmers.gamma.clients;

import it.chalmers.gamma.groups.SuperGroupId;
import java.util.List;
import java.util.Set;

public record ClientRestriction(ClientRestrictionId id, List<SuperGroupId> superGroups) {
  public ClientRestriction {
    superGroups = List.copyOf(superGroups);
  }

  public boolean requiresMembership() {
    return !superGroups.isEmpty();
  }

  public boolean allows(Set<SuperGroupId> memberships) {
    return !requiresMembership() || superGroups.stream().anyMatch(memberships::contains);
  }
}
