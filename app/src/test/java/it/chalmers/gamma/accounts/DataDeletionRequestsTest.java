package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AddDataDeletionRecipientRequest;
import it.chalmers.gamma.rpc.v1.ClearDataDeletionRequestRequest;
import it.chalmers.gamma.rpc.v1.DataDeletionReason;
import it.chalmers.gamma.rpc.v1.DataDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.GetDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.GetDataDeletionResponse;
import it.chalmers.gamma.rpc.v1.RemoveDataDeletionRecipientRequest;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What remains to be done outside Gamma after an account was deleted, and who gets mail of it. */
class DataDeletionRequestsTest extends GammaTest {

  private Person alice;
  private DataDeletionServiceRpc requests;

  @BeforeEach
  void anAdminIsSignedIn() {
    this.alice = given.admin("alice");
    this.requests = signIn(alice).rpc(DataDeletionServiceRpc.class);
  }

  @Test
  void aDeletedAccountIsListedUntilAnAdminHasClearedIt() {
    var bob = given.member("bobby");
    var wiki = given.officialClient("wiki");
    given.approval(bob, wiki);
    Users.of(signIn(alice)).delete(bob);
    var today = LocalDate.now(ZoneId.of("Europe/Stockholm"));

    var open = show().getOpenRequestsList();

    assertThat(open)
        .singleElement()
        .satisfies(request -> {
          assertThat(request.getUserId()).isEqualTo(bob.id());
          assertThat(request.getCid()).isEqualTo("bobby");
          assertThat(request.getClientUid()).isEqualTo(wiki.id());
          assertThat(request.getClientName()).isEqualTo("wiki");
          assertThat(request.getReason())
              .isEqualTo(DataDeletionReason.DATA_DELETION_REASON_ACCOUNT_DELETED);
          assertThat(request.getCreatedOn()).isEqualTo(today.toString());
          assertThat(request.getDeadline()).isEqualTo(today.plusMonths(1).toString());
          assertThat(request.getOverdue()).isFalse();
        });

    clear(open.getFirst().getId());

    assertThat(show().getOpenRequestsList()).isEmpty();
    assertThat(show().getClearedRequestsList())
        .singleElement()
        .satisfies(request -> {
          assertThat(request.getUserId()).isEqualTo(bob.id());
          assertThat(request.getClearedByName()).isEqualTo("Test 'alice' Person");
          assertThat(request.getClearedOn()).isEqualTo(today.toString());
        });
    assertThat(Stored.tablesWith(db, "bobby")).isEmpty();
  }

  @Test
  void clearingWhatIsNotARequestIsNotFound() {
    var refused = refused(() -> clear("../admin"));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The request was not found.");
    clear(UUID.randomUUID().toString());
  }

  @Test
  void anAddressGetsTheMailUntilItIsRemoved() {
    add(" dpo@example.org ");
    assertThat(show().getRecipientsList()).containsExactly("dpo@example.org");

    var again = refused(() -> add("dpo@example.org"));

    assertThat(again.code()).isEqualTo("invalid_argument");
    assertThat(again.fields()).isEqualTo(Map.of("email", "Already gets the email"));
    remove("dpo@example.org");
    remove("dpo@example.org");
    assertThat(show().getRecipientsList()).isEmpty();
  }

  @Test
  void whatIsNotAnEmailOrTooLongDoesNotGetTheMail() {
    for (String wrong : List.of("", "dpo@example", "a".repeat(89) + "@example.org")) {
      var refused = refused(() -> add(wrong));

      assertThat(refused.fields()).isEqualTo(Map.of("email", "Not a valid email"));
    }
    assertThat(show().getRecipientsList()).isEmpty();
  }

  private GetDataDeletionResponse show() {
    return requests.getDataDeletion(GetDataDeletionRequest.getDefaultInstance());
  }

  private void clear(String id) {
    requests.clearDataDeletionRequest(
        ClearDataDeletionRequestRequest.newBuilder().setId(id).build());
  }

  private void add(String email) {
    requests.addDataDeletionRecipient(
        AddDataDeletionRecipientRequest.newBuilder().setEmail(email).build());
  }

  private void remove(String email) {
    requests.removeDataDeletionRecipient(
        RemoveDataDeletionRecipientRequest.newBuilder().setEmail(email).build());
  }
}
