package it.chalmers.gamma.deletion;

import static java.util.stream.Collectors.toSet;

import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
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
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.ADMIN)
public class DataDeletionRpc implements DataDeletionServiceRpc {

  private final DeletionRequests requests;
  private final DeletionMail mail;
  private final Profiles profiles;

  DataDeletionRpc(DeletionRequests requests, DeletionMail mail, Profiles profiles) {
    this.requests = requests;
    this.mail = mail;
    this.profiles = profiles;
  }

  @Override
  public GetDataDeletionResponse getDataDeletion(GetDataDeletionRequest request) {
    var response = GetDataDeletionResponse.newBuilder().addAllRecipients(this.mail.recipients());
    var today = DeletionRequest.today();
    for (var open : this.requests.open()) {
      response.addOpenRequests(
          OpenDataDeletionRequest.newBuilder()
              .setId(open.id().toString())
              .setUserId(open.userId().toString())
              .setCid(open.cid().value())
              .setClientUid(open.clientUid().toString())
              .setClientName(open.clientName())
              .setReason(reason(open))
              .setCreatedOn(text(open.createdOn()))
              .setDeadline(text(open.deadline()))
              .setOverdue(open.isOverdue(today))
              .setDaysLeft(open.daysLeft(today))
              .setReApprovedOn(text(open.reApprovedOn())));
    }
    var cleared = this.requests.cleared();
    var administrators =
        this.profiles.find(
            cleared.stream()
                .map(DeletionRequest::clearedBy)
                .filter(Objects::nonNull)
                .collect(toSet()));
    for (var done : cleared) {
      var message =
          ClearedDataDeletionRequest.newBuilder()
              .setId(done.id().toString())
              .setUserId(done.userId().toString())
              .setClientUid(done.clientUid().toString())
              .setReason(reason(done))
              .setCreatedOn(text(done.createdOn()))
              .setClearedOn(text(done.clearedOn()));
      if (done.clearedBy() != null
          && administrators.get(done.clearedBy()) instanceof PublicProfile administrator) {
        message.setClearedByName(administrator.fullName());
      }
      response.addClearedRequests(message);
    }
    return response.build();
  }

  private static DataDeletionReason reason(DeletionRequest request) {
    return switch (request.reason()) {
      case ACCOUNT_DELETED -> DataDeletionReason.DATA_DELETION_REASON_ACCOUNT_DELETED;
      case APPROVAL_REVOKED -> DataDeletionReason.DATA_DELETION_REASON_APPROVAL_RETRACTED;
    };
  }

  private static String text(@Nullable LocalDate date) {
    return date == null ? "" : date.toString();
  }

  @Override
  public ClearDataDeletionRequestResponse clearDataDeletionRequest(
      ClearDataDeletionRequestRequest request) {
    this.requests.clear(
        Id.parse(request.getId(), () -> Refusal.notFound("The request was not found.")));
    return ClearDataDeletionRequestResponse.getDefaultInstance();
  }

  @Override
  public AddDataDeletionRecipientResponse addDataDeletionRecipient(
      AddDataDeletionRecipientRequest request) {
    String email = request.getEmail().trim();
    if (Email.RULE.problemWith(email) != null) throw Refusal.field("email", "Not a valid email");
    this.mail.addRecipient(new Email(email));
    return AddDataDeletionRecipientResponse.getDefaultInstance();
  }

  @Override
  public RemoveDataDeletionRecipientResponse removeDataDeletionRecipient(
      RemoveDataDeletionRecipientRequest request) {
    this.mail.removeRecipient(request.getEmail());
    return RemoveDataDeletionRecipientResponse.getDefaultInstance();
  }
}
