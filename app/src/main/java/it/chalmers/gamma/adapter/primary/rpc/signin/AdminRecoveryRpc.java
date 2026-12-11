package it.chalmers.gamma.adapter.primary.rpc.signin;

import it.chalmers.gamma.app.signin.SignInMethodsFacade;
import it.chalmers.gamma.rpc.v1.AdminRecoveryServiceRpc;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryResponse;
import org.springframework.stereotype.Component;

/**
 * Whether an admin recovery link can be used. Using it starts a sign-in setup session, so the page
 * posts that to Gamma itself (see {@code SignInPagesController}). Only without signing in (see
 * {@code RpcAccessRules}), and the facade checks that too.
 */
@Component
public class AdminRecoveryRpc implements AdminRecoveryServiceRpc {

  private final SignInMethodsFacade signInMethodsFacade;

  public AdminRecoveryRpc(SignInMethodsFacade signInMethodsFacade) {
    this.signInMethodsFacade = signInMethodsFacade;
  }

  @Override
  public GetAdminRecoveryResponse getAdminRecovery(GetAdminRecoveryRequest request) {
    return GetAdminRecoveryResponse.newBuilder().setValid(isAllowed(request.getToken())).build();
  }

  private boolean isAllowed(String token) {
    if (token.isBlank()) {
      return false;
    }
    try {
      return this.signInMethodsFacade.isAdminRecoveryAllowed(token);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }
}
