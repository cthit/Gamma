package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.UserId;
import java.util.List;
import java.util.Set;

public interface MembershipQueries {
  record Membership(GroupSummary group, PostSummary post, String unofficialPostName) {}

  List<Membership> memberships(UserId user);

  List<Membership> membershipsForInfoKey(UserId user, ApiKeyId key);

  Set<SuperGroupId> superGroupsOf(UserId user);
}
