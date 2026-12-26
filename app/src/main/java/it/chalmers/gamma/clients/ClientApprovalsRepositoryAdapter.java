package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.JdbcRows;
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
  public boolean isApprovedByUser(UserId user, ClientUid client) {
    return JdbcRows.exists(
        db,
        "SELECT 1 FROM g_user_approval WHERE user_id=? AND client_uid=?",
        user.value(),
        client.value());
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
