package it.chalmers.gamma.adapter.secondary.jdbc.client.approvals;

import it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class ClientApprovalsRepositoryAdapter implements ClientApprovalsRepository {
  private final JdbcTemplate db;

  public ClientApprovalsRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public void addClientApproval(UserId user, ClientUid client) {
    db.update(
        "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES(?,?,now()) ON CONFLICT DO NOTHING",
        user.value(),
        client.value());
  }

  @Override
  public Set<UserId> approvedUsers(Set<UserId> users, ClientUid client) {
    if (users.isEmpty()) return Set.of();
    return Set.copyOf(
        db.query(
            "SELECT user_id FROM g_user_approval WHERE client_uid=? AND user_id=ANY(?)",
            (r, n) -> new UserId(JdbcRows.uuid(r, "user_id")),
            client.value(),
            users.stream().map(UserId::value).toArray(UUID[]::new)));
  }

  @Override
  public void deleteUserApproval(ClientUid client, UserId user) {
    db.update(
        "DELETE FROM g_user_approval WHERE user_id=? AND client_uid=?",
        user.value(),
        client.value());
  }

  @Override
  public void rememberWithdrawnContact(UserId user, ClientUid client) {
    db.update(
        """
        INSERT INTO g_withdrawn_client_contact(user_id,client_uid)
        SELECT a.user_id,a.client_uid FROM g_user_approval a JOIN g_client_summary c USING(client_uid)
        WHERE a.user_id=? AND a.client_uid=? AND NOT c.official
        ON CONFLICT DO NOTHING
        """,
        user.value(),
        client.value());
  }

  @Override
  public void dismissWithdrawnContact(UserId user, ClientUid client) {
    db.update(
        "DELETE FROM g_withdrawn_client_contact WHERE user_id=? AND client_uid=?",
        user.value(),
        client.value());
  }
}
