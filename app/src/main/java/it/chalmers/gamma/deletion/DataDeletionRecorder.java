package it.chalmers.gamma.deletion;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import org.springframework.stereotype.Service;

@Service
public class DataDeletionRecorder {

  private final DataDeletionRequestRepository requests;
  private final DeletionClients clients;

  public DataDeletionRecorder(DataDeletionRequestRepository requests, DeletionClients clients) {
    this.requests = requests;
    this.clients = clients;
  }

  public void recordAccountDeletion(UserId user) {
    clients
        .officialApprovals(user)
        .forEach(client -> create(user, client, DataDeletionReason.ACCOUNT_DELETED));
  }

  public void recordApprovalRevoked(UserId user, ClientUid clientUid) {
    clients
        .officialApproval(user, clientUid)
        .ifPresent(client -> create(user, client, DataDeletionReason.APPROVAL_REVOKED));
  }

  public void recordReApproval(UserId userId, ClientUid clientUid) {
    requests.markReApproved(userId, clientUid);
  }

  private void create(UserId user, DeletionClients.Official client, DataDeletionReason reason) {
    requests.create(user, client.id(), client.name(), reason);
  }
}
