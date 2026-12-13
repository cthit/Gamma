package it.chalmers.gamma.app.user;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.apikey.domain.ApiKeyType;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.approval.ClientGrants;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.MembershipQueries;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class UserProfiles {
  private final AccessGuard access;
  private final ProfileQueries profiles;
  private final MembershipQueries memberships;
  private final ClientGrants approvals;

  public UserProfiles(
      AccessGuard access,
      ProfileQueries profiles,
      MembershipQueries memberships,
      ClientGrants approvals) {
    this.access = access;
    this.profiles = profiles;
    this.memberships = memberships;
    this.approvals = approvals;
  }

  public Optional<PublicProfile> forClient(UUID id) {
    var user = new UserId(id);
    access.require(userHasAcceptedClient(user, approvals));
    return profiles.publicProfile(user);
  }

  public Optional<WithGroups> withGroupsForClient(UUID id) {
    return forClient(id)
        .map(profile -> withGroups(profile, memberships.memberships(new UserId(id))));
  }

  public Optional<WithGroups> forInfoKey(UUID id) {
    var key = access.requireApi(ApiKeyType.INFO).keyId();
    var user = new UserId(id);
    return profiles
        .publicProfile(user)
        .map(profile -> withGroups(profile, memberships.membershipsForInfoKey(user, key)));
  }

  private static WithGroups withGroups(
      PublicProfile profile, List<MembershipQueries.Membership> groups) {
    return new WithGroups(
        profile, groups.stream().map(m -> new Membership(m.group(), m.post())).toList());
  }

  public Optional<AdminProfile> getExtendedAsAdmin(UUID id) {
    access.require(isAdmin());
    return profiles.administrativeProfile(new UserId(id));
  }

  public record Membership(GroupSummary group, PostSummary post) {}

  public record WithGroups(PublicProfile user, List<Membership> groups) {
    public WithGroups {
      groups = List.copyOf(groups);
    }
  }
}
