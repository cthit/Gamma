package it.chalmers.gamma.accounts;

import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionRequest;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionResponse;
import it.chalmers.gamma.testing.Browser;

record OwnAccountDeletion(AccountDeletionServiceRpc rpc) {

  OwnAccountDeletion(Browser browser) {
    this(browser.rpc(AccountDeletionServiceRpc.class));
  }

  GetAccountDeletionResponse show() {
    return this.rpc.getAccountDeletion(GetAccountDeletionRequest.getDefaultInstance());
  }

  void delete(String password) {
    this.rpc.deleteAccount(DeleteAccountRequest.newBuilder().setPassword(password).build());
  }

  void deleteWithClients(String password) {
    this.rpc.deleteAccount(
        DeleteAccountRequest.newBuilder().setPassword(password).setClientDataDeleted(true).build());
  }
}
