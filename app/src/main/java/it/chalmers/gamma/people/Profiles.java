package it.chalmers.gamma.people;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toUnmodifiableMap;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Snapshot;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.stereotype.Repository;

@Repository
@Snapshot
public class Profiles {
  private record Shown(PublicProfile profile, boolean locked) {}

  private final Db db;

  Profiles(Db db) {
    this.db = db;
  }

  public Optional<PublicProfile> find(UserId id) {
    return Optional.ofNullable(find(Set.of(id)).get(id));
  }

  public Map<UserId, PublicProfile> find(Set<UserId> ids) {
    if (ids.isEmpty()) return Map.of();
    var visible = visibleToCaller(ids);
    return this.db
        .list(
            "SELECT "
                + PublicProfile.COLUMNS
                + ",u.locked FROM g_public_profile u"
                + " WHERE u.user_id = ANY (?)",
            row -> new Shown(PublicProfile.read(row), row.is("locked")),
            ids)
        .stream()
        .filter(visible)
        .map(Shown::profile)
        .collect(toUnmodifiableMap(profile -> new UserId(profile.id()), identity()));
  }

  private Predicate<Shown> visibleToCaller(Set<UserId> ids) {
    return switch (Caller.current()) {
      case Caller.Member member ->
          shown -> !shown.locked() || member.isAdmin() || isOwner(member.userId(), shown);
      case Caller.SigningIn signingIn -> shown -> isOwner(signingIn.userId(), shown);
      case SignInSetupAuthentication setup ->
          shown -> !setup.isExpired() && setup.userId().equals(shown.profile().id());
      case Caller.Service service ->
          switch (service.keyType()) {
            case INFO -> shown -> !shown.locked();
            case ACCOUNT_SCAFFOLD -> shown -> true;
            case CLIENT -> {
              var approving = service.client().map(client -> approving(client, ids));
              yield shown ->
                  !shown.locked()
                      && approving.filter(users -> users.contains(id(shown))).isPresent();
            }
            case ALLOW_LIST -> shown -> false;
          };
      case Caller.Gamma ignored -> shown -> !shown.locked();
      case Caller.Nobody ignored -> shown -> false;
    };
  }

  public boolean isApprovedBy(UserId user) {
    return !approving(Caller.client(), Set.of(user)).isEmpty();
  }

  private Set<UserId> approving(ClientUid client, Set<UserId> users) {
    return Set.copyOf(
        this.db.list(
            """
            SELECT user_id FROM g_consent_contact
            WHERE approved AND client_uid=? AND user_id = ANY (?)
            """,
            row -> new UserId(row.uuid("user_id")),
            client,
            users));
  }

  private static boolean isOwner(UserId user, Shown shown) {
    return user.equals(id(shown));
  }

  private static UserId id(Shown shown) {
    return new UserId(shown.profile().id());
  }
}
