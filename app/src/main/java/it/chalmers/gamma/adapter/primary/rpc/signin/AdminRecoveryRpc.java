package it.chalmers.gamma.adapter.primary.rpc.signin;

import it.chalmers.gamma.app.signin.AdminRecovery;
import it.chalmers.gamma.rpc.v1.AdminRecoveryServiceRpc;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryResponse;
import org.springframework.stereotype.Component;

@Component
public class AdminRecoveryRpc implements AdminRecoveryServiceRpc {

  private final AdminRecovery adminRecovery;

  public AdminRecoveryRpc(AdminRecovery adminRecovery) {
    this.adminRecovery = adminRecovery;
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
      return this.adminRecovery.isValid(token);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }
}
