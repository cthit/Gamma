package it.chalmers.gamma.people;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toUnmodifiableMap;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import it.chalmers.gamma.platform.db.Snapshot;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.stereotype.Repository;

@Repository
@Snapshot
public class Profiles {
  public record Name(UserId id, String cid, String nick, String firstName, String lastName) {}

  public record SessionProfile(
      String cid, String nick, String avatarVersion, boolean hasPassword) {}

  private record Candidate(PublicProfile profile, boolean locked) {
    static Candidate read(Row row) {
      return new Candidate(PublicProfile.read(row), row.is("locked"));
    }

    boolean unlocked() {
      return !this.locked;
    }

    boolean belongsTo(UserId user) {
      return user.value().equals(this.profile.id());
    }
  }

  private static final String SELECT =
      "SELECT " + PublicProfile.COLUMNS + ",u.locked FROM g_public_profile u ";

  private final Db db;

  Profiles(Db db) {
    this.db = db;
  }

  public List<Name> namesForAdminList() {
    if (!Caller.isAdmin()) throw Refusal.denied();
    return this.db.list(
        "SELECT user_id,cid,nick,first_name,last_name FROM g_user",
        row ->
            new Name(
                new UserId(row.uuid("user_id")),
                row.text("cid"),
                row.text("nick"),
                row.text("first_name"),
                row.text("last_name")));
  }

  public Optional<SessionProfile> forSession() {
    return this.db.find(
        """
        SELECT u.cid,u.nick,p.avatar_uri,u.password IS NOT NULL AS has_password
        FROM g_user u JOIN g_public_profile p USING (user_id)
        WHERE u.user_id=?
        """,
        row ->
            new SessionProfile(
                row.text("cid"),
                row.text("nick"),
                ImageUri.userAvatarVersion(ImageUri.orNull(row.text("avatar_uri"))),
                row.is("has_password")),
        Caller.me());
  }

  public Optional<PublicProfile> find(UserId id) {
    return Optional.ofNullable(find(Set.of(id)).get(id));
  }

  public Optional<PublicProfile> findForClient(UserId id) {
    var approved =
        peopleWhoApproved(Caller.client(), Set.of(id)).findFirst().orElseThrow(Refusal::denied);
    return approved.locked() ? Optional.empty() : Optional.of(approved.profile());
  }

  public Map<UserId, PublicProfile> find(Set<UserId> ids) {
    if (ids.isEmpty()) return Map.of();
    return visibleToCaller(ids)
        .map(Candidate::profile)
        .collect(toUnmodifiableMap(profile -> new UserId(profile.id()), identity()));
  }

  private Stream<Candidate> visibleToCaller(Set<UserId> ids) {
    return switch (Caller.current()) {
      case Caller.Member member ->
          profiles(ids)
              .filter(person ->
                  person.unlocked() || member.isAdmin() || person.belongsTo(member.userId()));
      case Caller.SigningIn signingIn ->
          profiles(ids).filter(person -> person.belongsTo(signingIn.userId()));
      case SignInSetupAuthentication setup ->
          profiles(ids)
              .filter(person -> !setup.isExpired() && setup.userId().equals(person.profile().id()));
      case Caller.Service service ->
          switch (service.keyType()) {
            case INFO -> profiles(ids).filter(Candidate::unlocked);
            case ACCOUNT_SCAFFOLD -> profiles(ids);
            case CLIENT ->
                service.client().stream()
                    .flatMap(client -> peopleWhoApproved(client, ids))
                    .filter(Candidate::unlocked);
            case ALLOW_LIST -> Stream.empty();
          };
      case Caller.Gamma ignored -> profiles(ids).filter(Candidate::unlocked);
      case Caller.Nobody ignored -> Stream.empty();
    };
  }

  private Stream<Candidate> profiles(Set<UserId> ids) {
    return this.db.list(SELECT + "WHERE u.user_id = ANY (?)", Candidate::read, ids).stream();
  }

  private Stream<Candidate> peopleWhoApproved(ClientUid client, Set<UserId> ids) {
    return this.db
        .list(
            SELECT
                + """
                JOIN g_consent_contact c USING (user_id)
                WHERE c.approved AND c.client_uid=? AND u.user_id = ANY (?)
                """,
            Candidate::read,
            client,
            ids)
        .stream();
  }
}
