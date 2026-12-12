package it.chalmers.gamma.adapter.secondary.jdbc.client.approvals;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.exists;

import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class ClientApprovalsRepositoryAdapter implements ClientApprovalsRepository {
  private final JdbcTemplate db;
  private final ClientRepository clients;

  public ClientApprovalsRepositoryAdapter(JdbcTemplate db, ClientRepository clients) {
    this.clients = clients;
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
    return exists(
        db,
        "SELECT 1 FROM g_user_approval WHERE user_id=? AND client_uid=?",
        user.value(),
        client.value());
  }

  @Override
  public List<Client> getClientsByUserApproved(UserId id) {
    return clients.getAllByIds(
        db.query(
            "SELECT client_uid FROM g_user_approval WHERE user_id=?",
            (r, n) -> new ClientUid(r.getObject(1, UUID.class)),
            id.value()));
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
        "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES(?,?) ON CONFLICT DO NOTHING",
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

  @Override
  public List<Client> getWithdrawnContacts(UserId id) {
    return clients.getAllByIds(
        db.query(
            "SELECT client_uid FROM g_withdrawn_client_contact WHERE user_id=?",
            (r, n) -> new ClientUid(r.getObject(1, UUID.class)),
            id.value()));
  }
}
