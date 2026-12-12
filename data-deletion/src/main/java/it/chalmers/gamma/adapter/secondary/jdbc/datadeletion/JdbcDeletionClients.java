package it.chalmers.gamma.adapter.secondary.jdbc.datadeletion;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.one;
import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.uuid;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.datadeletion.DeletionClients;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.domain.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcDeletionClients implements DeletionClients {
  private static final String OFFICIAL =
      """
      SELECT c.client_uid, c.pretty_name
        FROM g_user_approval a JOIN g_client c USING(client_uid)
        JOIN g_text t ON t.text_id=c.description
       WHERE a.user_id=? AND c.official
      """;
  private final JdbcTemplate db;
  private final ProfileVisibility visibility;

  public JdbcDeletionClients(JdbcTemplate db, ProfileVisibility visibility) {
    this.db = db;
    this.visibility = visibility;
  }

  private static Official official(ResultSet row, int index) throws SQLException {
    return new Official(
        new ClientUid(uuid(row, "client_uid")), new PrettyName(row.getString("pretty_name")));
  }

  @Override
  public List<Official> officialApprovals(UserId user) {
    return db.query(OFFICIAL, JdbcDeletionClients::official, user.value());
  }

  @Override
  public Optional<Official> officialApproval(UserId user, ClientUid client) {
    return one(
        db,
        OFFICIAL + " AND c.client_uid=?",
        JdbcDeletionClients::official,
        user.value(),
        client.value());
  }

  @Override
  public List<Shared> sharedWith(UserId user) {
    return db.query(
        """
        WITH shared AS (
          SELECT client_uid FROM g_user_approval WHERE user_id=?
          UNION
          SELECT client_uid FROM g_withdrawn_client_contact WHERE user_id=?
        )
        SELECT c.pretty_name,c.official,u.user_id,u.email,u.first_name,u.nick,u.last_name,u.locked
          FROM shared JOIN g_client c USING(client_uid)
          JOIN g_text t ON t.text_id=c.description
          LEFT JOIN g_user u ON u.user_id=c.created_by
         WHERE c.official OR u.email IS NOT NULL
        """,
        (r, n) ->
            new Shared(
                r.getString("pretty_name"),
                r.getBoolean("official") ? Optional.empty() : Optional.of(owner(r))),
        user.value(),
        user.value());
  }

  private Owner owner(ResultSet row) throws SQLException {
    UserId id = new UserId(uuid(row, "user_id"));
    Email email = new Email(row.getString("email"));
    if (!visibility.haveAccessToUser(id, row.getBoolean("locked"))) {
      return new Owner(id, email, null, email.value());
    }
    String first = row.getString("first_name");
    return new Owner(
        id,
        email,
        first,
        "%s '%s' %s".formatted(first, row.getString("nick"), row.getString("last_name")));
  }

  @Override
  public List<String> ownedBy(UserId user) {
    return db.queryForList(
        """
        SELECT c.pretty_name FROM g_client c JOIN g_text t ON t.text_id=c.description WHERE c.created_by=?
        """,
        String.class,
        user.value());
  }
}
