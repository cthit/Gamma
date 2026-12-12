package it.chalmers.gamma.adapter.primary.rpc.me;

import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.datadeletion.DeletionOverview;
import it.chalmers.gamma.app.user.DeleteAccount;
import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.DeleteAccountResponse;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionRequest;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionResponse;
import it.chalmers.gamma.security.signin.CurrentSignIn;
import org.springframework.stereotype.Component;

/**
 * Deleting the signed in user's account. Accounts without a password must have confirmed their
 * sign-in recently instead (see {@code RpcAccessRules.me}), which {@link DeleteAccount#deleteMe}
 * checks again under the lock that recovery and credential changes take.
 */
@Component
public class AccountDeletionRpc implements AccountDeletionServiceRpc {

  private final DeleteAccount deleteAccount;
  private final DeletionOverview overview;
  private final CurrentSignIn currentSignIn;

  public AccountDeletionRpc(
      DeleteAccount deleteAccount, DeletionOverview overview, CurrentSignIn currentSignIn) {
    this.overview = overview;
    this.deleteAccount = deleteAccount;
    this.currentSignIn = currentSignIn;
  }

  @Override
  public GetAccountDeletionResponse getAccountDeletion(GetAccountDeletionRequest request) {
    DeletionOverview.Overview overview = this.overview.forCurrentUser();
    return GetAccountDeletionResponse.newBuilder()
        .addAllOwnedClients(overview.ownedClients())
        .addAllOfficialClients(overview.officialClients())
        .setHasClearedDeletionRecords(overview.hasClearedDeletionRecords())
        .addAllClientOwners(ClientOwnerContacts.of(overview))
        .build();
  }

  @Override
  public DeleteAccountResponse deleteAccount(DeleteAccountRequest request) {
    try {
      this.deleteAccount.deleteMe(request.getPassword(), request.getClientDataDeleted());
    } catch (DeleteAccount.ConfirmationExpiredException e) {
      throw MeRpc.confirmSignIn();
    } catch (DeleteAccount.ClientDataAcknowledgementRequiredException e) {
      throw RpcException.invalidField(
          "clientDataDeleted",
          "Confirm that you have deleted the personal data collected through your clients.");
    } catch (IllegalArgumentException e) {
      throw RpcException.invalidField("password", "Incorrect password");
    }

    // The account's sessions were revoked with it. End this one right away as well.
    this.currentSignIn.end(RpcContext.request(), RpcContext.response());
    return DeleteAccountResponse.getDefaultInstance();
  }
}
