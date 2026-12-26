package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AcceptedClient;
import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.DismissContactReminderRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsResponse;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The page with the clients that may see the account. */
class AcceptedClientsTest extends GammaTest {

  private Person bob;
  private Given.Client first;
  private Given.Client second;
  private AcceptedClientsServiceRpc clients;

  @BeforeEach
  void twoClientsOfAliceMaySeeBob() {
    var alice = given.member("alice");
    this.bob = given.member("bobby");
    this.first = given.clientOf(alice, "first");
    this.second = given.clientOf(alice, "second");
    for (var client : List.of(first, second)) {
      given.approval(bob, client);
      given.approval(alice, client);
    }
    this.clients = signIn(bob).rpc(AcceptedClientsServiceRpc.class);
  }

  @Test
  void withdrawingAnApprovalLeavesTheOthersAndRemindsOfTheOwner() {
    retract(first.id());

    var page = show();
    assertThat(page.getAcceptedClientsList())
        .extracting(AcceptedClient::getName)
        .containsExactly("second");
    assertThat(page.getWithdrawnContactsList())
        .extracting(AcceptedClient::getName)
        .containsExactly("first");
    assertThat(page.getClientOwnersList())
        .singleElement()
        .satisfies(owner -> assertThat(owner.getClientsList()).containsExactly("first", "second"));
    assertThat(db.queryForList("SELECT 1 FROM g_user_approval WHERE user_id<>?", bob.uuid()))
        .hasSize(2);
  }

  @Test
  void aReminderIsDismissedForOneClient() {
    retract(first.id());
    retract(second.id());

    dismiss(first.id());

    assertThat(show().getWithdrawnContactsList())
        .extracting(AcceptedClient::getName)
        .containsExactly("second");
  }

  @Test
  void whatIsNotAnIdIsNotFound() {
    var refused = List.of(refused(() -> retract("../admin")), refused(() -> dismiss("../admin")));

    assertThat(refused).extracting(Refused::code).containsOnly("not_found");
    assertThat(refused).extracting(Refused::text).containsOnly("Not found");
    assertThat(show().getAcceptedClientsList()).hasSize(2);
  }

  private GetAcceptedClientsResponse show() {
    return clients.getAcceptedClients(GetAcceptedClientsRequest.getDefaultInstance());
  }

  private void retract(String client) {
    clients.retractApproval(RetractApprovalRequest.newBuilder().setClientUid(client).build());
  }

  private void dismiss(String client) {
    clients.dismissContactReminder(
        DismissContactReminderRequest.newBuilder().setClientUid(client).build());
  }
}
