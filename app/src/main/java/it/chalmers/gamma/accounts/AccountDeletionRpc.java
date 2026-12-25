package it.chalmers.gamma.accounts;

import it.chalmers.gamma.deletion.DeletionOverview;
import it.chalmers.gamma.deletion.ClientOwnerContacts;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.DeleteAccountResponse;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionRequest;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionResponse;
import it.chalmers.gamma.signin.CurrentSignIn;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.RECENT_MEMBER_IF_PASSWORDLESS)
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

    this.currentSignIn.end(RpcContext.request(), RpcContext.response());
    return DeleteAccountResponse.getDefaultInstance();
  }
}
