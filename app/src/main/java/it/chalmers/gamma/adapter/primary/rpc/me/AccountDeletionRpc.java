package it.chalmers.gamma.adapter.primary.rpc.me;

import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.user.MeFacade;
import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.DeleteAccountResponse;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionRequest;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionResponse;
import it.chalmers.gamma.security.signin.CurrentSignIn;
import org.springframework.stereotype.Component;

/**
 * Deleting the signed in user's account. Accounts without a password must have confirmed their
 * sign-in recently instead (see {@code RpcAccessRules.me}), which {@link MeFacade#deleteMe} checks
 * again under the lock that recovery and credential changes take.
 */
@Component
public class AccountDeletionRpc implements AccountDeletionServiceRpc {

  private final MeFacade meFacade;
  private final CurrentSignIn currentSignIn;

  public AccountDeletionRpc(MeFacade meFacade, CurrentSignIn currentSignIn) {
    this.meFacade = meFacade;
    this.currentSignIn = currentSignIn;
  }

  @Override
  public GetAccountDeletionResponse getAccountDeletion(GetAccountDeletionRequest request) {
    MeFacade.AccountDeletionOverviewDTO overview = this.meFacade.getAccountDeletionOverview();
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
      this.meFacade.deleteMe(request.getPassword(), request.getClientDataDeleted());
    } catch (MeFacade.ConfirmationExpiredException e) {
      throw MeRpc.confirmSignIn();
    } catch (MeFacade.ClientDataAcknowledgementRequiredException e) {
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
