package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.UserRepository.UserNotFoundException;

public interface RecoverySettings {
  boolean isEmailRecoveryEnabled(UserId userId) throws UserNotFoundException;

  void setEmailRecoveryEnabled(UserId userId, boolean enabled) throws UserNotFoundException;

  boolean emailRecoveryRequiresVerification(UserId userId) throws UserNotFoundException;

  void requireEmailRecoveryVerification(UserId userId) throws UserNotFoundException;

  void confirmRecoveryEmail(UserId userId) throws UserNotFoundException;
}
