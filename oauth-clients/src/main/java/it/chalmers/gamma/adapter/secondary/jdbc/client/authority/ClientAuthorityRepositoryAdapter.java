package it.chalmers.gamma.adapter.secondary.jdbc.client.authority;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.authority.Authority;
import it.chalmers.gamma.app.client.domain.authority.AuthorityName;
import it.chalmers.gamma.app.client.domain.authority.AuthoritySuperGroupPost;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.domain.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
      var visible = visibleUsers(id, name);
      if (!visible.isEmpty()) {
        db.update(
            "DELETE FROM g_client_authority_user WHERE client_uid=? AND authority_name=? AND user_id = ANY (?)",
            id,
            name,
            visible.toArray(UUID[]::new));
      }
      for (var user : authority.users())
        db.update(
            "INSERT INTO g_client_authority_user(client_uid,authority_name,user_id,created_at) VALUES(?,?,?,now())",
            id,
            name,
            user.value());
      db.update(
          "DELETE FROM g_client_authority_super_group WHERE client_uid=? AND authority_name=?",
          id,
          name);
      for (var group : authority.superGroups())
        db.update(
            "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,?,?,now())",
            id,
            name,
            group.value());
      db.update(
          "DELETE FROM g_client_authority_super_group_post WHERE client_uid=? AND authority_name=?",
          id,
          name);
      for (var entry : authority.superGroupPosts())
        db.update(
            "INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,post_id,created_at) VALUES(?,?,?,?,now())",
            id,
            name,
            entry.superGroup().value(),
            entry.post().value());
    } catch (DataIntegrityViolationException e) {
      if (e.getMostSpecificCause() instanceof PSQLException pg && "23503".equals(pg.getSQLState()))
        throw new NotCompleteClientAuthorityException();
      throw e;
    }
  }

  private List<UUID> visibleUsers(UUID id, String name) {
    var visible = new ArrayList<UUID>();
    db.query(
        """
        SELECT u.user_id,u.locked FROM g_client_authority_user au
        JOIN g_user u USING(user_id)
        WHERE au.client_uid=? AND au.authority_name=?
        """,
        row -> {
          var user = new UserId(uuid(row, "user_id"));
          if (visibility.haveAccessToUser(user, row.getBoolean("locked")))
            visible.add(user.value());
        },
        id,
        name);
    return visible;
  }

  @Override
  public List<AuthorityName> names(ClientUid id) {
    return db.query(
        "SELECT authority_name FROM g_client_authority WHERE client_uid=?",
        (row, n) -> AuthorityName.valueOf(row.getString("authority_name")),
        id.value());
  }

  @Override
  public List<Authority> getAllByClient(ClientUid id) {
    return read(id, "", id.value());
  }

  @Override
  public Optional<Authority> get(ClientUid id, AuthorityName name) {
    return read(id, " AND a.authority_name=?", id.value(), name.value()).stream().findFirst();
  }

  private List<Authority> read(ClientUid id, String filter, Object... parameters) {
    var members = new LinkedHashMap<AuthorityName, Members>();
    db.query(
        """
        WITH assignments AS (
          SELECT client_uid,authority_name,super_group_id,NULL::uuid AS post_id,NULL::uuid AS user_id
          FROM g_client_authority_super_group
          UNION ALL
          SELECT client_uid,authority_name,super_group_id,post_id,NULL
          FROM g_client_authority_super_group_post
          UNION ALL
          SELECT client_uid,authority_name,NULL,NULL,user_id
          FROM g_client_authority_user
        )
        SELECT a.authority_name,m.super_group_id,m.post_id,m.user_id,u.locked
        FROM g_client_authority a
        LEFT JOIN assignments m USING(client_uid,authority_name)
        LEFT JOIN g_user u ON u.user_id=m.user_id
        WHERE a.client_uid=?
        """
            + filter,
        row -> {
          var name = AuthorityName.valueOf(row.getString("authority_name"));
          members.computeIfAbsent(name, ignored -> new Members()).add(row, visibility);
        },
        parameters);
    return members.entrySet().stream()
        .map(entry -> entry.getValue().authority(id, entry.getKey()))
        .toList();
  }

  private static final class Members {
    private final List<SuperGroupId> groups = new ArrayList<>();
    private final List<AuthoritySuperGroupPost> posts = new ArrayList<>();
    private final List<UserId> people = new ArrayList<>();

    void add(ResultSet row, ProfileVisibility visibility) throws SQLException {
      UUID user = uuid(row, "user_id");
      UUID group = uuid(row, "super_group_id");
      UUID post = uuid(row, "post_id");
      if (user != null) {
        var id = new UserId(user);
        if (visibility.haveAccessToUser(id, row.getBoolean("locked"))) people.add(id);
      } else if (post != null) {
        posts.add(new AuthoritySuperGroupPost(new SuperGroupId(group), new PostId(post)));
      } else if (group != null) {
        groups.add(new SuperGroupId(group));
      }
    }

    Authority authority(ClientUid client, AuthorityName name) {
      return new Authority(client, name, groups, posts, people);
    }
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
