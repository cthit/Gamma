package it.chalmers.gamma.adapter.primary.rpc.admin;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.datadeletion.DataDeletionFacade;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRecipientRepository;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.rpc.v1.AddDataDeletionRecipientRequest;
import it.chalmers.gamma.rpc.v1.AddDataDeletionRecipientResponse;
import it.chalmers.gamma.rpc.v1.ClearDataDeletionRequestRequest;
import it.chalmers.gamma.rpc.v1.ClearDataDeletionRequestResponse;
import it.chalmers.gamma.rpc.v1.ClearedDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.DataDeletionReason;
import it.chalmers.gamma.rpc.v1.DataDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.GetDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.GetDataDeletionResponse;
import it.chalmers.gamma.rpc.v1.OpenDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.RemoveDataDeletionRecipientRequest;
import it.chalmers.gamma.rpc.v1.RemoveDataDeletionRecipientResponse;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class DataDeletionRpc implements DataDeletionServiceRpc {

  private final DataDeletionFacade dataDeletionFacade;

  public DataDeletionRpc(DataDeletionFacade dataDeletionFacade) {
    this.dataDeletionFacade = dataDeletionFacade;
  }

  @Override
  public GetDataDeletionResponse getDataDeletion(GetDataDeletionRequest request) {
    GetDataDeletionResponse.Builder response = GetDataDeletionResponse.newBuilder();
    for (DataDeletionFacade.OpenRequestDTO open : this.dataDeletionFacade.getOpenRequests()) {
      response.addOpenRequests(
          OpenDataDeletionRequest.newBuilder()
              .setId(open.id().toString())
              .setUserId(open.userId().toString())
              .setCid(open.cid())
              .setClientUid(open.clientUid().toString())
              .setClientName(open.clientName())
              .setReason(reason(open.reason()))
              .setCreatedOn(date(open.createdOn()))
              .setDeadline(date(open.deadline()))
              .setOverdue(open.overdue())
              .setDaysLeft(Math.toIntExact(open.daysLeft()))
              .setReApprovedOn(date(open.reApprovedOn())));
    }
    for (DataDeletionFacade.ClearedRequestDTO cleared :
        this.dataDeletionFacade.getClearedRequests()) {
      ClearedDataDeletionRequest.Builder builder =
          ClearedDataDeletionRequest.newBuilder()
              .setId(cleared.id().toString())
              .setUserId(cleared.userId().toString())
              .setClientUid(cleared.clientUid().toString())
              .setReason(reason(cleared.reason()))
              .setCreatedOn(date(cleared.createdOn()))
              .setClearedOn(date(cleared.clearedOn()));
      if (cleared.clearedByName() != null) {
        builder.setClearedByName(cleared.clearedByName());
      }
      response.addClearedRequests(builder);
    }
    return response.addAllRecipients(this.dataDeletionFacade.getRecipients()).build();
  }

  @Override
  public ClearDataDeletionRequestResponse clearDataDeletionRequest(
      ClearDataDeletionRequestRequest request) {
    UUID id;
    try {
      id = UUID.fromString(request.getId());
    } catch (IllegalArgumentException e) {
      throw RpcException.notFound("The request was not found.");
    }
    try {
      this.dataDeletionFacade.clear(id);
    } catch (DataDeletionRequestRepository.RequestNotFoundException
        | DataDeletionRequestRepository.AlreadyClearedException e) {
      // Someone else cleared it meanwhile, which is what was asked for.
    }
    return ClearDataDeletionRequestResponse.getDefaultInstance();
  }

  @Override
  public AddDataDeletionRecipientResponse addDataDeletionRecipient(
      AddDataDeletionRecipientRequest request) {
    try {
      this.dataDeletionFacade.addRecipient(request.getEmail());
    } catch (IllegalArgumentException e) {
      throw RpcException.invalidField("email", "Not a valid email");
    } catch (DataDeletionRecipientRepository.RecipientAlreadyExistsException e) {
      throw RpcException.invalidField("email", "Already gets the email");
    }
    return AddDataDeletionRecipientResponse.getDefaultInstance();
  }

  @Override
  public RemoveDataDeletionRecipientResponse removeDataDeletionRecipient(
      RemoveDataDeletionRecipientRequest request) {
    try {
      this.dataDeletionFacade.removeRecipient(request.getEmail());
    } catch (DataDeletionRecipientRepository.RecipientNotFoundException
        | IllegalArgumentException e) {
      // Already removed.
    }
    return RemoveDataDeletionRecipientResponse.getDefaultInstance();
  }

  private static DataDeletionReason reason(String reason) {
    return switch (it.chalmers.gamma.app.datadeletion.domain.DataDeletionReason.valueOf(reason)) {
      case ACCOUNT_DELETED -> DataDeletionReason.DATA_DELETION_REASON_ACCOUNT_DELETED;
      case APPROVAL_REVOKED -> DataDeletionReason.DATA_DELETION_REASON_APPROVAL_RETRACTED;
    };
  }

  private static String date(LocalDate date) {
    return date == null ? "" : date.toString();
  }
}
