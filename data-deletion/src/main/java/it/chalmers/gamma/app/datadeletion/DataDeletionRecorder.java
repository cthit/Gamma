package it.chalmers.gamma.app.datadeletion;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionReason;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import org.springframework.stereotype.Service;

@Service
public class DataDeletionRecorder {

  private final DataDeletionRequestRepository requests;
  private final DeletionClients clients;

  public DataDeletionRecorder(DataDeletionRequestRepository requests, DeletionClients clients) {
    this.requests = requests;
    this.clients = clients;
  }

  public void recordAccountDeletion(GammaUser user) {
    clients
        .officialApprovals(user.id())
        .forEach(client -> create(user, client, DataDeletionReason.ACCOUNT_DELETED));
  }

  public void recordApprovalRevoked(GammaUser user, ClientUid clientUid) {
    clients
        .officialApproval(user.id(), clientUid)
        .ifPresent(client -> create(user, client, DataDeletionReason.APPROVAL_REVOKED));
  }

  public void recordReApproval(UserId userId, ClientUid clientUid) {
    requests.markReApproved(userId, clientUid);
  }

  private void create(GammaUser user, DeletionClients.Official client, DataDeletionReason reason) {
    requests.create(user.id(), user.cid(), client.id(), client.name(), reason);
  }
}
