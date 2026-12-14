package it.chalmers.gamma.app.client.domain.restriction;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.supergroup.domain.*;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClientRestrictionTest {
  @Test
  void emptyRestrictionsAllowAccountsWithoutMemberships() {
    var restriction = new ClientRestriction(ClientRestrictionId.generate(), List.of());
    assertFalse(restriction.requiresMembership());
    assertTrue(restriction.allows(Set.of()));
  }

  @Test
  void oneMatchingGroupIdentityIsEnough() {
    var committee = SuperGroupId.generate();
    var board = SuperGroupId.generate();
    var restriction =
        new ClientRestriction(ClientRestrictionId.generate(), List.of(committee, board));
    assertTrue(restriction.requiresMembership());
    assertFalse(restriction.allows(Set.of()));
    assertFalse(restriction.allows(Set.of(SuperGroupId.generate())));
    assertTrue(restriction.allows(Set.of(board, SuperGroupId.generate())));
  }
}
