package it.chalmers.gamma.app.consent;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.ClientUserOwner;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientApprovals {

  private final AccessGuard accessGuard;
  private final ClientRepository clientRepository;
  private final DataDeletionRecorder dataDeletionRecorder;
  private final AuthorizationRevocations authorizations;

  public ClientApprovals(
      AccessGuard accessGuard,
      ClientRepository clientRepository,
      DataDeletionRecorder dataDeletionRecorder,
      AuthorizationRevocations authorizations) {
    this.accessGuard = accessGuard;
    this.clientRepository = clientRepository;
    this.dataDeletionRecorder = dataDeletionRecorder;
    this.authorizations = authorizations;
  }

  public List<ApprovedClient> getSignedInUserApprovals() {
    UserId id = accessGuard.requireUser().gammaUser().id();
    return this.clientRepository.getClientsByUserApproved(id).stream()
        .map(ApprovedClient::new)
        .toList();
  }

  @Transactional
  public void deleteUserApproval(UUID clientUid) {
    GammaUser me = accessGuard.requireUser().gammaUser();
    ClientUid uid = new ClientUid(clientUid);
    this.dataDeletionRecorder.recordApprovalRevoked(me, uid);
    if (this.clientRepository.isApprovedByUser(me.id(), uid)) {
      this.clientRepository
          .get(uid)
          .filter(client -> client.owner() instanceof ClientUserOwner)
          .ifPresent(client ->
              this.clientRepository.rememberWithdrawnContact(me.id(), client.clientUid()));
    }
    this.clientRepository.deleteUserApproval(uid, me.id());
    this.authorizations.revokeForUser(me.id().value().toString(), clientUid.toString());
  }

  public List<ApprovedClient> getWithdrawnContacts() {
    UserId id = accessGuard.requireUser().gammaUser().id();
    return this.clientRepository.getWithdrawnContacts(id).stream()
        .map(ApprovedClient::new)
        .toList();
  }

  public void dismissWithdrawnContact(UUID clientUid) {
    this.clientRepository.dismissWithdrawnContact(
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
