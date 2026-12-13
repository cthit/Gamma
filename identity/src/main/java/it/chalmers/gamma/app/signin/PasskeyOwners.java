package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;

@FunctionalInterface
public interface PasskeyOwners {
  record Owner(UserId user, String handle, long sessionGeneration) {}

  Optional<Owner> activeOwner(String credentialId);
}
