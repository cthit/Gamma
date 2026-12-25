package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;

public interface AuthorizationRevocations {
  void revokeApproval(UserId user, ClientUid client);

  void revokeUser(UserId user);
}
