package it.chalmers.gamma.adapter.secondary.jdbc.client.approvals;

import it.chalmers.gamma.app.consent.ApprovedClients;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcApprovedClients implements ApprovedClients {
  private static final String SELECT =
      """
      SELECT c.client_uid, c.pretty_name, t.en
      FROM g_client c JOIN g_text t ON t.text_id=c.description
      """;
  private final JdbcTemplate db;

  public JdbcApprovedClients(JdbcTemplate db) {
    this.db = db;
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
                row.getString("en")),
        user.value());
  }
}
