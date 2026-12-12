package it.chalmers.gamma.adapter.secondary.jdbc.client.approvals;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.user.AccountQueries;
import it.chalmers.gamma.app.client.domain.ClientId;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class ClientApprovalsRepositoryAdapter implements ClientApprovalsRepository {
  private final JdbcTemplate db;
  private final AccountQueries accounts;

  public ClientApprovalsRepositoryAdapter(JdbcTemplate db, AccountQueries accounts) {
    this.db = db;
    this.accounts = accounts;
  }

  @Override
  public List<GammaUser> getAllByClientUid(ClientUid id) {
    return accounts.profiles(
        " JOIN g_user_approval ua ON ua.user_id=u.user_id WHERE ua.client_uid=?", id.value());
  }

  @Override
  public List<GammaUser> getAllByClientId(ClientId id) {
    return accounts.profiles(
        " JOIN g_user_approval ua ON ua.user_id=u.user_id JOIN g_client c ON c.client_uid=ua.client_uid WHERE c.client_id=?",
        id.value());
  }
}
