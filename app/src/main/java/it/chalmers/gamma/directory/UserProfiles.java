package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.GroupSummary;
import it.chalmers.gamma.groups.Memberships;
import it.chalmers.gamma.groups.Post;
import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Snapshot;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * One person, for a service with an API key.
 *
 * <p>An INFO key shows everyone, but only their groups of the types chosen for the key. The key of
 * a client only shows people who have approved the client, with all their groups. Asking for anyone
 * else is refused. Nobody sees locked accounts: they are not found.
 */
@Service
@Snapshot
public class UserProfiles {
  private final Profiles profiles;
  private final Memberships memberships;

  UserProfiles(Profiles profiles, Memberships memberships) {
    this.profiles = profiles;
    this.memberships = memberships;
  }

  public Optional<PublicProfile> forApiKey(UUID id) {
    var user = new UserId(id);
    if (!mayAskFor(user)) throw Refusal.denied();
    return this.profiles.find(user);
  }

  private boolean mayAskFor(UserId user) {
    return Caller.current() instanceof Caller.Service service
        && switch (service.keyType()) {
          case INFO -> true;
          case CLIENT -> this.profiles.isApprovedBy(user);
          case ALLOW_LIST, ACCOUNT_SCAFFOLD -> false;
        };
  }

  public record WithGroups(PublicProfile user, List<Membership> groups) {}

  /** Public JSON, with these names in this order. */
  public record Membership(GroupSummary group, Post post) {}

  public Optional<WithGroups> withGroupsForApiKey(UUID id) {
    return forApiKey(id).map(profile -> new WithGroups(profile, groupsOf(new UserId(id))));
  }

  private List<Membership> groupsOf(UserId user) {
    var shown =
        Caller.current() instanceof Caller.Service key && key.keyType() == ApiKeyType.INFO
            ? this.memberships.shownToInfoKey(key.keyId(), user)
            : this.memberships.of(user);
    return shown.stream()
        .map(membership -> new Membership(membership.group(), membership.post()))
        .toList();
  }
}
