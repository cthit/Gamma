package it.chalmers.gamma.deletion;

import static it.chalmers.gamma.platform.db.JdbcRows.one;
import static it.chalmers.gamma.platform.db.JdbcRows.uuid;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.PrettyName;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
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
  private final Profiles profiles;

  public JdbcDeletionClients(JdbcTemplate db, Profiles profiles) {
    this.db = db;
    this.profiles = profiles;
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

  private record SharedRow(String client, UserId owner, Email email) {}

  @Override
  public List<Shared> sharedWith(UserId user) {
    var rows =
        db.query(
            """
            WITH shared AS (SELECT DISTINCT client_uid FROM g_consent_contact WHERE user_id=?)
            SELECT c.pretty_name,c.official,u.user_id,u.email
              FROM shared JOIN g_client_summary c USING(client_uid)
              LEFT JOIN g_client_owner_contact u USING(client_uid)
             WHERE c.official OR u.email IS NOT NULL
            """,
            (r, n) ->
                r.getBoolean("official")
                    ? new SharedRow(r.getString("pretty_name"), null, null)
                    : new SharedRow(
                        r.getString("pretty_name"),
                        new UserId(uuid(r, "user_id")),
                        new Email(r.getString("email"))),
            user.value());
    var names =
        this.profiles.find(
            rows.stream()
                .map(SharedRow::owner)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
    return rows.stream()
        .map(row ->
            new Shared(
                row.client(),
                Optional.ofNullable(row.owner())
                    .map(owner -> owner(owner, row.email(), names.get(owner)))))
        .toList();
  }

  /** Someone the caller may not see is only an address. */
  private static Owner owner(UserId id, Email email, @Nullable PublicProfile profile) {
    return profile == null
        ? new Owner(id, email, null, email.value())
        : new Owner(id, email, profile.firstName(), profile.fullName());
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
