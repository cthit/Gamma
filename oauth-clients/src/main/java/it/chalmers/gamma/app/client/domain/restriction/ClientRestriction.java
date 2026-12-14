package it.chalmers.gamma.app.client.domain.restriction;

import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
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
