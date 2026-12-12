package it.chalmers.gamma.app.client.domain.restriction;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.supergroup.domain.*;
import it.chalmers.gamma.app.user.domain.Name;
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
    var committee = group();
    var board = group();
    var restriction =
        new ClientRestriction(ClientRestrictionId.generate(), List.of(committee, board));
    assertTrue(restriction.requiresMembership());
    assertFalse(restriction.allows(Set.of()));
    assertFalse(restriction.allows(Set.of(group().id())));
    assertTrue(restriction.allows(Set.of(board.id(), group().id())));
  }

  private static SuperGroup group() {
    return new SuperGroup(
        SuperGroupId.generate(),
        0,
        new Name("digit"),
        new PrettyName("digIT"),
        new SuperGroupType("committee"),
        new Text());
  }
}
