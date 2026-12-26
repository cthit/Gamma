package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;

public interface ClientApprovalsRepository {

  boolean isApprovedByUser(UserId user, ClientUid client);

  void addClientApproval(UserId userId, ClientUid clientUid);

  void deleteUserApproval(ClientUid clientUid, UserId userId);

  void rememberWithdrawnContact(UserId userId, ClientUid clientUid);

  void dismissWithdrawnContact(UserId userId, ClientUid clientUid);
}
