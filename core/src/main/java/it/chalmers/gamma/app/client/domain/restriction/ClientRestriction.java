package it.chalmers.gamma.app.client.domain.restriction;

import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import java.util.List;

public record ClientRestriction(ClientRestrictionId id, List<SuperGroup> superGroups) {
  public ClientRestriction {
    superGroups = List.copyOf(superGroups);
  }
}
