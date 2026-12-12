package it.chalmers.gamma.adapter.primary.rpc.me;

import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.clear;
import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.fails;
import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.fieldMessage;
import static it.chalmers.gamma.adapter.primary.rpc.me.MeRpcTestSupport.signInAndCall;
import static org.junit.jupiter.api.Assertions.assertEquals;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.user.MeFacade;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.DismissContactReminderRequest;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AccountDeletionRpcTest {

  private final MeRpcTestSupport.RecordingSignIn signIn = new MeRpcTestSupport.RecordingSignIn();
  private final List<String> deleted = new ArrayList<>();

  @BeforeEach
  void signIn() {
    signInAndCall(MeRpcTestSupport.user());
  }

  @AfterEach
  void signOut() {
    clear();
  }

  private final MeFacade meFacade =
      new MeFacade(
          new AccessGuard(new AuthenticationExtractor(), null),
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null) {
        @Override
        public void deleteMe(String password, boolean clientDataDeleted) {
          if (!password.equals("password1337")) {
            throw new IllegalArgumentException();
          }
          if (!clientDataDeleted) {
            throw new ClientDataAcknowledgementRequiredException();
          }
          deleted.add(password);
        }

        @Override
        public void deleteUserApproval(UUID clientUid) {
          deleted.add("approval " + clientUid);
        }

        @Override
        public void dismissWithdrawnContact(UUID clientUid) {
          deleted.add("reminder " + clientUid);
        }
      };

  private final AccountDeletionRpc rpc = new AccountDeletionRpc(this.meFacade, this.signIn);

  @Test
  void aWrongPasswordDeletesNothing() {
    assertEquals(
        "Incorrect password",
        fieldMessage(() ->
            this.rpc.deleteAccount(
                DeleteAccountRequest.newBuilder()
                    .setPassword("wrong")
                    .setClientDataDeleted(true)
                    .build())));
    assertEquals(List.of(), this.deleted);
    assertEquals(0, this.signIn.ended);
  }

  @Test
  void ownersOfClientsMustConfirmTheyDeletedTheirData() {
    assertEquals(
        "Confirm that you have deleted the personal data collected through your clients.",
        fieldMessage(() ->
            this.rpc.deleteAccount(
                DeleteAccountRequest.newBuilder().setPassword("password1337").build())));
    assertEquals(List.of(), this.deleted);
  }

  @Test
  void deletingTheAccountEndsTheSession() {
    this.rpc.deleteAccount(
        DeleteAccountRequest.newBuilder()
            .setPassword("password1337")
            .setClientDataDeleted(true)
            .build());
    assertEquals(List.of("password1337"), this.deleted);
    assertEquals(1, this.signIn.ended);
  }

  @Test
  void approvalsAndRemindersAreFoundByTheirClient() {
    AcceptedClientsRpc clients = new AcceptedClientsRpc(this.meFacade);
    UUID client = UUID.randomUUID();

    clients.retractApproval(
        RetractApprovalRequest.newBuilder().setClientUid(client.toString()).build());
    clients.dismissContactReminder(
        DismissContactReminderRequest.newBuilder().setClientUid(client.toString()).build());
    assertEquals(List.of("approval " + client, "reminder " + client), this.deleted);

    fails(
        RpcCode.NOT_FOUND,
        () ->
            clients.retractApproval(
                RetractApprovalRequest.newBuilder().setClientUid("../admin").build()));
  }
}
