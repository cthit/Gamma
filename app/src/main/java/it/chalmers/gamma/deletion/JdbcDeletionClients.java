package it.chalmers.gamma.deletion;

import static it.chalmers.gamma.platform.db.JdbcRows.one;
import static it.chalmers.gamma.platform.db.JdbcRows.uuid;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.ProfileVisibility;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.PrettyName;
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
        FROM g_consent_contact a JOIN g_client_summary c USING(client_uid)
       WHERE a.user_id=? AND a.approved AND c.official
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
        WITH shared AS (SELECT DISTINCT client_uid FROM g_consent_contact WHERE user_id=?)
        SELECT c.pretty_name,c.official,u.user_id,u.email,u.first_name,u.nick,u.last_name,u.locked
          FROM shared JOIN g_client_summary c USING(client_uid)
          LEFT JOIN g_client_owner_contact u USING(client_uid)
         WHERE c.official OR u.email IS NOT NULL
        """,
        (r, n) ->
            new Shared(
                r.getString("pretty_name"),
                r.getBoolean("official") ? Optional.empty() : Optional.of(owner(r))),
        user.value());
  }

  private Owner owner(ResultSet row) throws SQLException {
    UserId id = new UserId(uuid(row, "user_id"));
    Email email = new Email(row.getString("email"));
    if (!visibility.visible(id, row.getBoolean("locked"))) {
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
        SELECT c.pretty_name FROM g_client_summary c WHERE c.created_by=?
        """,
        String.class,
        user.value());
  }
}
