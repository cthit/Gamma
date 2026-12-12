package it.chalmers.gamma.app.user;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.apikey.domain.ApiKeyType;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.MembershipQueries;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class UserProfiles {
  private final AccessGuard access;
  private final ProfileQueries profiles;
  private final MembershipQueries memberships;
  private final ClientApprovalsRepository approvals;

  public UserProfiles(
      AccessGuard access,
      ProfileQueries profiles,
      MembershipQueries memberships,
      ClientApprovalsRepository approvals) {
    this.access = access;
    this.profiles = profiles;
    this.memberships = memberships;
    this.approvals = approvals;
  }

  public Optional<PublicProfile> get(UUID id) {
    var user = new UserId(id);
    access.requireEither(
        isSignedIn(), userHasAcceptedClient(user, approvals), isApi(ApiKeyType.INFO));
    return profiles.publicProfile(user);
  }

  public Optional<WithGroups> getWithGroups(UUID id) {
    return get(id)
        .map(profile ->
            new WithGroups(
                profile,
                memberships.memberships(new UserId(id)).stream()
                    .map(m -> new Membership(m.group(), m.post()))
                    .toList()));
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
