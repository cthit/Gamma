package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Set;

public interface MembershipQueries {
  record Membership(GroupSummary group, PostSummary post, String unofficialPostName) {}

  List<Membership> memberships(UserId user);

  List<Membership> membershipsForInfoKey(UserId user, ApiKeyId key);

  Set<SuperGroupId> superGroupsOf(UserId user);
}
