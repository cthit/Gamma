package it.chalmers.gamma.adapter.primary.rpc.me;

import it.chalmers.gamma.app.user.MeFacade;
import it.chalmers.gamma.rpc.v1.AcceptedClient;
import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.DismissContactReminderRequest;
import it.chalmers.gamma.rpc.v1.DismissContactReminderResponse;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsResponse;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.rpc.v1.RetractApprovalResponse;
import org.springframework.stereotype.Component;

/** The clients the signed in user has approved. Every method only concerns their own approvals. */
@Component
public class AcceptedClientsRpc implements AcceptedClientsServiceRpc {

  private final MeFacade meFacade;

  public AcceptedClientsRpc(MeFacade meFacade) {
    this.meFacade = meFacade;
  }

  @Override
  public GetAcceptedClientsResponse getAcceptedClients(GetAcceptedClientsRequest request) {
    return GetAcceptedClientsResponse.newBuilder()
        .addAllAcceptedClients(
            this.meFacade.getSignedInUserApprovals().stream()
                .map(AcceptedClientsRpc::toMessage)
                .toList())
        .addAllWithdrawnContacts(
            this.meFacade.getWithdrawnContacts().stream()
                .map(AcceptedClientsRpc::toMessage)
                .toList())
        .addAllClientOwners(ClientOwnerContacts.of(this.meFacade.getAccountDeletionOverview()))
        .build();
  }

  private static AcceptedClient toMessage(MeFacade.UserApprovedClientDTO client) {
    return AcceptedClient.newBuilder()
        .setClientUid(client.clientUid().toString())
        .setName(client.name())
        .setDescription(client.enDescription())
        .build();
  }

  @Override
  public RetractApprovalResponse retractApproval(RetractApprovalRequest request) {
    this.meFacade.deleteUserApproval(MeRpc.uuid(request.getClientUid()));
    return RetractApprovalResponse.getDefaultInstance();
  }

  @Override
  public DismissContactReminderResponse dismissContactReminder(
      DismissContactReminderRequest request) {
    this.meFacade.dismissWithdrawnContact(MeRpc.uuid(request.getClientUid()));
    return DismissContactReminderResponse.getDefaultInstance();
  }
}
