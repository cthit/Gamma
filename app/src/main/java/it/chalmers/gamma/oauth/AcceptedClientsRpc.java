package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.deletion.ClientOwnerContacts;
import it.chalmers.gamma.deletion.DeletionOverview;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.AcceptedClient;
import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.DismissContactReminderRequest;
import it.chalmers.gamma.rpc.v1.DismissContactReminderResponse;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsResponse;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.rpc.v1.RetractApprovalResponse;
import org.springframework.stereotype.Component;

@Component
public class AcceptedClientsRpc implements AcceptedClientsServiceRpc {

  private final AcceptedClients clients;
  private final DeletionOverview deletion;

  AcceptedClientsRpc(AcceptedClients clients, DeletionOverview deletion) {
    this.clients = clients;
    this.deletion = deletion;
  }

  @Override
  @Allow(Who.MEMBER)
  public GetAcceptedClientsResponse getAcceptedClients(GetAcceptedClientsRequest request) {
    var response = GetAcceptedClientsResponse.newBuilder();
    for (var client : this.clients.list()) {
      var shown =
          AcceptedClient.newBuilder()
              .setClientUid(client.clientUid().toString())
              .setName(client.name())
              .setDescription(client.description());
      if (client.approved()) {
        response.addAcceptedClients(shown);
      } else {
        response.addWithdrawnContacts(shown);
      }
    }
    return response
        .addAllClientOwners(ClientOwnerContacts.of(this.deletion.forCurrentUser()))
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public RetractApprovalResponse retractApproval(RetractApprovalRequest request) {
    this.clients.retract(client(request.getClientUid()));
    return RetractApprovalResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.MEMBER)
  public DismissContactReminderResponse dismissContactReminder(
      DismissContactReminderRequest request) {
    this.clients.dismissReminder(client(request.getClientUid()));
    return DismissContactReminderResponse.getDefaultInstance();
  }

  private static ClientUid client(String uid) {
    return new ClientUid(Id.parse(uid, () -> Refusal.notFound("Not found")));
  }
}
