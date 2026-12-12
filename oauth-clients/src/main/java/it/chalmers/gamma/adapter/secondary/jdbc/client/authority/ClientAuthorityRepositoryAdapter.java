package it.chalmers.gamma.adapter.secondary.jdbc.client.authority;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.group.PostRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.SuperGroupRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.user.PublicProfileRows;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.authority.Authority;
import it.chalmers.gamma.app.client.domain.authority.AuthorityName;
import it.chalmers.gamma.app.client.domain.authority.AuthoritySuperGroupPost;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class ClientAuthorityRepositoryAdapter implements ClientAuthorityRepository {
  private final JdbcTemplate db;
  private final ProfileVisibility visibility;

  public ClientAuthorityRepositoryAdapter(JdbcTemplate db, ProfileVisibility visibility) {
    this.db = db;
    this.visibility = visibility;
  }

  @Override
  public void create(ClientUid client, AuthorityName name)
      throws ClientAuthorityAlreadyExistsException {
    if (db.update(
            "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,?,now()) ON CONFLICT DO NOTHING",
            client.value(),
            name.value())
        == 0) throw new ClientAuthorityAlreadyExistsException(name.value());
  }

  @Override
  public void delete(ClientUid client, AuthorityName name) throws ClientAuthorityNotFoundException {
    if (db.update(
            "DELETE FROM g_client_authority WHERE client_uid=? AND authority_name=?",
            client.value(),
            name.value())
        == 0) throw new ClientAuthorityNotFoundException();
  }

  @Override
  public void lockChanges() {
    db.execute("SELECT pg_advisory_xact_lock(7102465)");
  }

  @Override
  public void save(Authority authority) {
    var id = authority.client().value();
    var name = authority.name().value();
    if (one(
            db,
            "SELECT 1 FROM g_client_authority WHERE client_uid=? AND authority_name=? FOR UPDATE",
            (r, n) -> r.getInt(1),
            id,
            name)
        .isEmpty()) throw new ClientAuthorityNotFoundRuntimeException();
    try {
      for (var user : visibleUsers(id, name))
        db.update(
            "DELETE FROM g_client_authority_user WHERE client_uid=? AND authority_name=? AND user_id=?",
            id,
            name,
            user.id());
      for (var user : authority.users())
        db.update(
            "INSERT INTO g_client_authority_user(client_uid,authority_name,user_id,created_at) VALUES(?,?,?,now())",
            id,
            name,
            user.id());
      db.update(
          "DELETE FROM g_client_authority_super_group WHERE client_uid=? AND authority_name=?",
          id,
          name);
      for (var group : authority.superGroups())
        db.update(
            "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,?,?,now())",
            id,
            name,
            group.id().value());
      db.update(
          "DELETE FROM g_client_authority_super_group_post WHERE client_uid=? AND authority_name=?",
          id,
          name);
      for (var entry : authority.superGroupPosts())
        db.update(
            "INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,post_id,created_at) VALUES(?,?,?,?,now())",
            id,
            name,
            entry.superGroup().id().value(),
            entry.post().id().value());
    } catch (DataIntegrityViolationException e) {
      if (e.getMostSpecificCause() instanceof PSQLException pg && "23503".equals(pg.getSQLState()))
        throw new NotCompleteClientAuthorityException();
      throw e;
    }
  }

  private List<PublicProfile> visibleUsers(UUID id, String name) {
    return db
        .query(
            "SELECT "
                + PublicProfileRows.PERSON
                + """
                ,u.locked FROM g_client_authority_user au
                JOIN g_user u USING(user_id)
                LEFT JOIN g_user_avatar_uri a USING(user_id)
                WHERE au.client_uid=? AND au.authority_name=?
                """,
            (r, n) ->
                visibility.haveAccessToUser(new UserId(uuid(r, "user_id")), r.getBoolean("locked"))
                    ? PublicProfileRows.profile(r, n)
                    : null,
            id,
            name)
        .stream()
        .filter(Objects::nonNull)
        .toList();
  }

  private Authority read(ClientUid client, AuthorityName authority) {
    var id = client.value();
    var name = authority.value();
    var groups =
        db.query(
            "SELECT "
                + SuperGroupRepositoryAdapter.COLUMNS
                + " FROM "
                + SuperGroupRepositoryAdapter.FROM
                + " JOIN g_client_authority_super_group ag ON ag.super_group_id=s.super_group_id WHERE ag.client_uid=? AND ag.authority_name=?",
            SuperGroupRepositoryAdapter::read,
            id,
            name);
    groups.sort(
        Comparator.comparing(group -> group.prettyName().value(), String.CASE_INSENSITIVE_ORDER));
    var posts =
        db.query(
            "SELECT "
                + SuperGroupRepositoryAdapter.COLUMNS
                + ","
                + PostRepositoryAdapter.COLUMNS
                + " FROM "
                + SuperGroupRepositoryAdapter.FROM
                + " JOIN g_client_authority_super_group_post ap ON ap.super_group_id=s.super_group_id JOIN ("
                + PostRepositoryAdapter.FROM
                + ") ON p.post_id=ap.post_id WHERE ap.client_uid=? AND ap.authority_name=?",
            (r, n) ->
                new AuthoritySuperGroupPost(
                    SuperGroupRepositoryAdapter.read(r, n), PostRepositoryAdapter.read(r, n)),
            id,
            name);
    posts.sort(
        Comparator.comparing(
                (AuthoritySuperGroupPost entry) -> entry.superGroup().prettyName().value())
            .thenComparing(entry -> entry.post().order().value()));
    return new Authority(
        client,
        authority,
        groups,
        posts,
        visibleUsers(id, name).stream()
            .sorted(Comparator.comparing(PublicProfile::nick, String.CASE_INSENSITIVE_ORDER))
            .toList());
  }

  @Override
  public List<Authority> getAllByClient(ClientUid id) {
    var names =
        db.queryForList(
            "SELECT authority_name FROM g_client_authority WHERE client_uid=?",
            String.class,
            id.value());
    return names.stream().map(name -> read(id, AuthorityName.valueOf(name))).toList();
  }

  @Override
  public Optional<Authority> get(ClientUid id, AuthorityName name) {
    if (!exists(
        db,
        "SELECT 1 FROM g_client_authority WHERE client_uid=? AND authority_name=?",
        id.value(),
        name.value())) return Optional.empty();
    return Optional.of(read(id, name));
  }

  @Override
  public List<AuthorityName> getAllByUser(ClientUid id, UserId user) {
    return db.query(
        """
        WITH held AS (SELECT g.super_group_id,m.post_id FROM g_membership m JOIN g_group g USING(group_id) WHERE m.user_id=?)
        SELECT authority_name FROM g_client_authority_user WHERE client_uid=? AND user_id=?
        UNION SELECT authority_name FROM g_client_authority_super_group JOIN held USING(super_group_id) WHERE client_uid=?
        UNION SELECT authority_name FROM g_client_authority_super_group_post JOIN held USING(super_group_id,post_id) WHERE client_uid=?
        """,
        (r, n) -> AuthorityName.valueOf(r.getString(1)),
        user.value(),
        id.value(),
        user.value(),
        id.value(),
        id.value());
  }
}
