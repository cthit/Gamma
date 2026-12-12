package it.chalmers.gamma.app.consent;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.ClientUserOwner;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientApprovals {

  private final UserRepository users;
  private final AccessGuard accessGuard;
  private final ClientRepository clientRepository;
  private final ClientApprovalsRepository approvals;
  private final DataDeletionRecorder dataDeletionRecorder;
  private final AuthorizationRevocations authorizations;

  public ClientApprovals(
      UserRepository users,
      AccessGuard accessGuard,
      ClientRepository clientRepository,
      ClientApprovalsRepository approvals,
      DataDeletionRecorder dataDeletionRecorder,
      AuthorizationRevocations authorizations) {
    this.users = users;
    this.accessGuard = accessGuard;
    this.clientRepository = clientRepository;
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

  public List<ApprovedClient> getSignedInUserApprovals() {
    UserId id = accessGuard.requireUser().gammaUser().id();
    return this.approvals.getClientsByUserApproved(id).stream().map(ApprovedClient::new).toList();
  }

  @Transactional
  public void deleteUserApproval(UUID clientUid) {
    GammaUser me = accessGuard.requireUser().gammaUser();
    ClientUid uid = new ClientUid(clientUid);
    this.dataDeletionRecorder.recordApprovalRevoked(me, uid);
    if (this.approvals.isApprovedByUser(me.id(), uid)) {
      this.clientRepository
          .get(uid)
          .filter(client -> client.owner() instanceof ClientUserOwner)
          .ifPresent(
              client -> this.approvals.rememberWithdrawnContact(me.id(), client.clientUid()));
    }
    this.approvals.deleteUserApproval(uid, me.id());
    this.authorizations.revokeForUser(me.id().value().toString(), clientUid.toString());
  }

  public List<ApprovedClient> getWithdrawnContacts() {
    UserId id = accessGuard.requireUser().gammaUser().id();
    return this.approvals.getWithdrawnContacts(id).stream().map(ApprovedClient::new).toList();
  }

  public void dismissWithdrawnContact(UUID clientUid) {
    this.approvals.dismissWithdrawnContact(
        accessGuard.requireUser().gammaUser().id(), new ClientUid(clientUid));
  }

  public record ApprovedClient(
      UUID clientUid,
      String name,
      String svDescription,
      String enDescription,
      List<String> scopes) {
    public ApprovedClient(Client client) {
      this(
          client.clientUid().value(),
          client.prettyName().value(),
          client.description().sv().value(),
          client.description().en().value(),
          client.scopes().stream().map(Enum::name).toList());
    }
  }
}
