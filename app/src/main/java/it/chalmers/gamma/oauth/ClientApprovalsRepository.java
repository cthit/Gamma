package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.directory.ClientGrants;

public interface ClientApprovalsRepository extends ClientGrants {

  void addClientApproval(UserId userId, ClientUid clientUid);

  void deleteUserApproval(ClientUid clientUid, UserId userId);

  void rememberWithdrawnContact(UserId userId, ClientUid clientUid);

  void dismissWithdrawnContact(UserId userId, ClientUid clientUid);
}
