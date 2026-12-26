package it.chalmers.gamma.directory;

import static it.chalmers.gamma.access.AccessGuard.*;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.GroupSummary;
import it.chalmers.gamma.groups.MembershipQueries;
import it.chalmers.gamma.groups.Post;
import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.PublicProfile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class UserProfiles {
  private final Profiles profiles;
  private final MembershipQueries memberships;

  UserProfiles(Profiles profiles, MembershipQueries memberships) {
    this.profiles = profiles;
    this.memberships = memberships;
  }

  /** A client only sees people who have approved it. */
  public Optional<PublicProfile> forApiKey(UUID id) {
    var user = new UserId(id);
    boolean allowed =
        Caller.current() instanceof Caller.Service service
            && switch (service.keyType()) {
              case INFO -> true;
              case CLIENT -> this.profiles.isApprovedBy(user);
              case ALLOW_LIST, ACCOUNT_SCAFFOLD -> false;
            };
    if (!allowed) throw new AccessGuard.AccessDeniedException();
    return this.profiles.find(user);
  }

  public Optional<WithGroups> withGroupsForApiKey(UUID id) {
    var user = new UserId(id);
    return forApiKey(id).map(profile -> withGroups(profile, groupsShownToCaller(user)));
  }

  private List<MembershipQueries.Membership> groupsShownToCaller(UserId user) {
    return Caller.current() instanceof Caller.Service key && key.keyType() == ApiKeyType.INFO
        ? memberships.membershipsForInfoKey(user, key.keyId())
        : memberships.memberships(user);
  }

  private static WithGroups withGroups(
      PublicProfile profile, List<MembershipQueries.Membership> groups) {
    return new WithGroups(
        profile, groups.stream().map(m -> new Membership(m.group(), m.post())).toList());
  }

  public record Membership(GroupSummary group, Post post) {}

  public record WithGroups(PublicProfile user, List<Membership> groups) {
    public WithGroups {
      groups = List.copyOf(groups);
    }
  }
}
