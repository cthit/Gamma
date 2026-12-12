package it.chalmers.gamma.app.consent;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.user.domain.AccountLock;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientApprovals {

  private final AccountLock users;
  private final AccessGuard accessGuard;
  private final ApprovedClients clients;
  private final ClientApprovalsRepository approvals;
  private final DataDeletionRecorder dataDeletionRecorder;
  private final AuthorizationRevocations authorizations;

  public ClientApprovals(
      AccountLock users,
      AccessGuard accessGuard,
      ApprovedClients clients,
      ClientApprovalsRepository approvals,
      DataDeletionRecorder dataDeletionRecorder,
      AuthorizationRevocations authorizations) {
    this.users = users;
    this.accessGuard = accessGuard;
    this.clients = clients;
    this.approvals = approvals;
    this.dataDeletionRecorder = dataDeletionRecorder;
    this.authorizations = authorizations;
  }

  @Transactional
  public void grant(UserId user, ClientUid client) {
    users.lockForUpdate(user);
    approvals.addClientApproval(user, client);
    approvals.dismissWithdrawnContact(user, client);
    dataDeletionRecorder.recordReApproval(user, client);
  }

  public List<ApprovedClients.Summary> getSignedInUserApprovals() {
    UserId id = accessGuard.requireUser().userId();
    return clients.current(id);
  }

  @Transactional
  public void deleteUserApproval(UUID clientUid) {
    GammaUser me = accessGuard.requireUser().gammaUser();
    ClientUid uid = new ClientUid(clientUid);
    this.dataDeletionRecorder.recordApprovalRevoked(me, uid);
    this.approvals.rememberWithdrawnContact(me.id(), uid);
    this.approvals.deleteUserApproval(uid, me.id());
    this.authorizations.revokeForUser(me.id().value().toString(), clientUid.toString());
  }

  public List<ApprovedClients.Summary> getWithdrawnContacts() {
    UserId id = accessGuard.requireUser().userId();
    return clients.withdrawn(id);
  }

  public void dismissWithdrawnContact(UUID clientUid) {
    this.approvals.dismissWithdrawnContact(
        accessGuard.requireUser().userId(), new ClientUid(clientUid));
  }
}
