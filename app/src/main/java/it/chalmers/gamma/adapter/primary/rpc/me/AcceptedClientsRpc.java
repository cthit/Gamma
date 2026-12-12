package it.chalmers.gamma.adapter.primary.rpc.me;

import it.chalmers.gamma.app.consent.ClientApprovals;
import it.chalmers.gamma.app.datadeletion.DeletionOverview;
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

  private final ClientApprovals approvals;
  private final DeletionOverview overview;

  public AcceptedClientsRpc(ClientApprovals approvals, DeletionOverview overview) {
    this.overview = overview;
    this.approvals = approvals;
  }

  @Override
  public GetAcceptedClientsResponse getAcceptedClients(GetAcceptedClientsRequest request) {
    return GetAcceptedClientsResponse.newBuilder()
        .addAllAcceptedClients(
            this.approvals.getSignedInUserApprovals().stream()
                .map(AcceptedClientsRpc::toMessage)
                .toList())
        .addAllWithdrawnContacts(
            this.approvals.getWithdrawnContacts().stream()
                .map(AcceptedClientsRpc::toMessage)
                .toList())
        .addAllClientOwners(ClientOwnerContacts.of(overview.forCurrentUser()))
        .build();
  }

  private static AcceptedClient toMessage(ClientApprovals.ApprovedClient client) {
    return AcceptedClient.newBuilder()
        .setClientUid(client.clientUid().toString())
        .setName(client.name())
        .setDescription(client.enDescription())
        .build();
  }

  @Override
  public RetractApprovalResponse retractApproval(RetractApprovalRequest request) {
    this.approvals.deleteUserApproval(MeRpc.uuid(request.getClientUid()));
    return RetractApprovalResponse.getDefaultInstance();
  }

  @Override
  public DismissContactReminderResponse dismissContactReminder(
      DismissContactReminderRequest request) {
    this.approvals.dismissWithdrawnContact(MeRpc.uuid(request.getClientUid()));
    return DismissContactReminderResponse.getDefaultInstance();
  }
}
