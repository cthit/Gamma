package it.chalmers.gamma.app.oauth2;

import org.jspecify.annotations.Nullable;

public interface AuthorizationRevocations {
  void revokeForUser(String principalName, @Nullable String registeredClientId);

  void revokeForClient(String registeredClientId);
}
