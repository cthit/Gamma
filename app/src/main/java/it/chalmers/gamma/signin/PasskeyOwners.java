package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import java.util.Optional;

@FunctionalInterface
public interface PasskeyOwners {
  record Owner(UserId user, String handle, long sessionGeneration) {}

  Optional<Owner> activeOwner(String credentialId);
}
