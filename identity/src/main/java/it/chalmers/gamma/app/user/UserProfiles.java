package it.chalmers.gamma.app.user;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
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

  public Optional<PublicProfile> forApiKey(UUID id) {
    var user = new UserId(id);
    access.requireEither(
        hasScope(ApiKeyScope.PROFILES_READ), userHasAcceptedClient(user, approvals));
    return profiles.publicProfile(user);
  }

  public Optional<WithGroups> withGroupsForApiKey(UUID id) {
    var user = new UserId(id);
    access.requireEither(
        hasAllScopes(ApiKeyScope.PROFILES_READ, ApiKeyScope.MEMBERSHIPS_READ),
        userHasAcceptedClient(user, approvals));
    return profiles
        .publicProfile(user)
        .map(profile -> withGroups(profile, groupsShownToCaller(user)));
  }

  public Optional<List<Membership>> groupsForApiKey(UUID id) {
    var user = new UserId(id);
    access.requireEither(
        hasScope(ApiKeyScope.MEMBERSHIPS_READ), userHasAcceptedClient(user, approvals));
    return profiles
        .publicProfile(user)
        .map(ignored ->
            groupsShownToCaller(user).stream()
                .map(m -> new Membership(m.group(), m.post()))
                .toList());
  }

  private List<MembershipQueries.Membership> groupsShownToCaller(UserId user) {
    return access.actor() instanceof Actor.Api key && key.hasScope(ApiKeyScope.MEMBERSHIPS_READ)
        ? memberships.membershipsForInfoKey(user, key.keyId())
        : memberships.memberships(user);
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
