package it.chalmers.gamma.app.client.domain.approval;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;

public interface ClientApprovalsRepository extends ClientGrants {

  void addClientApproval(UserId userId, ClientUid clientUid);

  void deleteUserApproval(ClientUid clientUid, UserId userId);

  void rememberWithdrawnContact(UserId userId, ClientUid clientUid);

  void dismissWithdrawnContact(UserId userId, ClientUid clientUid);
}
