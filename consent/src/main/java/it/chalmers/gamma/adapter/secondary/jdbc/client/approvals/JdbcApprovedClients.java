package it.chalmers.gamma.adapter.secondary.jdbc.client.approvals;

import it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.consent.ApprovedClients;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcApprovedClients implements ApprovedClients {
  private static final String SELECT =
      """
      SELECT c.client_uid, c.pretty_name, c.description
      FROM g_client_summary c
      """;
  private final JdbcTemplate db;

  public JdbcApprovedClients(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public Optional<Terms> terms(ClientUid client) {
    return JdbcRows.one(
        db,
        "SELECT scopes, owner_locked FROM g_client_consent WHERE client_uid=?",
        (r, n) ->
            new Terms(
                Arrays.asList((String[]) r.getArray("scopes").getArray()),
                r.getBoolean("owner_locked")),
        client.value());
  }

  @Override
  public List<Summary> current(UserId user) {
    return select(" JOIN g_user_approval a USING(client_uid) WHERE a.user_id=?", user);
  }

  @Override
  public List<Summary> withdrawn(UserId user) {
    return select(" JOIN g_withdrawn_client_contact a USING(client_uid) WHERE a.user_id=?", user);
  }

  private List<Summary> select(String membership, UserId user) {
    return db.query(
        SELECT + membership,
        (row, n) ->
            new Summary(
                row.getObject("client_uid", UUID.class),
                row.getString("pretty_name"),
                row.getString("description")),
        user.value());
  }
}
