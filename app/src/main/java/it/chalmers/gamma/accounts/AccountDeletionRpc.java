package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.deletion.DataHolders;
import it.chalmers.gamma.deletion.DeletionRequests;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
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
  private final DataHolders dataHolders;
  private final DeletionRequests deletionRequests;
  private final CurrentSignIn currentSignIn;

  AccountDeletionRpc(
      DeleteAccount deleteAccount,
      DataHolders dataHolders,
      DeletionRequests deletionRequests,
      CurrentSignIn currentSignIn) {
    this.deleteAccount = deleteAccount;
    this.dataHolders = dataHolders;
    this.deletionRequests = deletionRequests;
    this.currentSignIn = currentSignIn;
  }

  @Override
  public GetAccountDeletionResponse getAccountDeletion(GetAccountDeletionRequest request) {
    return GetAccountDeletionResponse.newBuilder()
        .addAllOwnedClients(this.dataHolders.ownClients())
        .addAllOfficialClients(this.dataHolders.officialClients())
        .setHasClearedDeletionRecords(this.deletionRequests.hasClearedFor(Caller.me()))
        .addAllClientOwners(this.dataHolders.owners())
        .build();
  }

  @Override
  public DeleteAccountResponse deleteAccount(DeleteAccountRequest request) {
    this.deleteAccount.deleteMe(request.getPassword(), request.getClientDataDeleted());
    this.currentSignIn.end(RpcContext.request(), RpcContext.response());
    return DeleteAccountResponse.getDefaultInstance();
  }
}
