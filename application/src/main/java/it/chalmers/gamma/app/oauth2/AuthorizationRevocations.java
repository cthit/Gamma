package it.chalmers.gamma.app.oauth2;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;

public interface AuthorizationRevocations {
  void revokeApproval(UserId user, ClientUid client);

  void revokeUser(UserId user);
}
