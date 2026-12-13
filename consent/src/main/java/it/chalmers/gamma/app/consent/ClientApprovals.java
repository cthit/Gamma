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
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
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
  public void grant(UserId user, ClientUid client, Set<String> requestedScopes) {
    users.lockForUpdate(user);
    var terms = clients.terms(client).orElseThrow(ConsentDeniedException::new);
    if (terms.ownerLocked()) throw new ConsentDeniedException();
    var requested =
        requestedScopes.stream()
            .map(scope -> scope.toLowerCase(Locale.ROOT))
            .collect(Collectors.toSet());
    if (!terms.consentScopes().equals(requested)) throw new ConsentDeniedException();
    approvals.addClientApproval(user, client);
    approvals.dismissWithdrawnContact(user, client);
    dataDeletionRecorder.recordReApproval(user, client);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Optional<Set<String>> approvedScopes(UserId user, ClientUid client) {
    if (!approvals.isApprovedByUser(user, client)) return Optional.empty();
    return clients.terms(client).map(ApprovedClients.Terms::consentScopes);
  }

  public static final class ConsentDeniedException extends RuntimeException {}

  public List<ApprovedClients.Summary> getSignedInUserApprovals() {
    UserId id = accessGuard.requireUser().userId();
    return clients.current(id);
  }

  @Transactional
  public void deleteUserApproval(UUID clientUid) {
    GammaUser me = accessGuard.requireUser().gammaUser();
    ClientUid uid = new ClientUid(clientUid);
    users.lockForUpdate(me.id());
    this.dataDeletionRecorder.recordApprovalRevoked(me, uid);
    this.approvals.rememberWithdrawnContact(me.id(), uid);
    this.approvals.deleteUserApproval(uid, me.id());
    this.authorizations.revokeApproval(me.id(), uid);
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
