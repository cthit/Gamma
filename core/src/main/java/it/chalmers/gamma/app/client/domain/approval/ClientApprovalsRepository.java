package it.chalmers.gamma.app.client.domain.approval;

import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;

public interface ClientApprovalsRepository {

  void addClientApproval(UserId userId, ClientUid clientUid);

  boolean isApprovedByUser(UserId userId, ClientUid clientUid);

  List<Client> getClientsByUserApproved(UserId id);

  void deleteUserApproval(ClientUid clientUid, UserId userId);

  void rememberWithdrawnContact(UserId userId, ClientUid clientUid);

  void dismissWithdrawnContact(UserId userId, ClientUid clientUid);

  List<Client> getWithdrawnContacts(UserId userId);
}
