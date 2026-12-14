package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.user.domain.UserRepository.UserNotFoundException;

public interface AccountStatus extends AccountLock {
  void lockSignInMethods(UserId userId) throws UserNotFoundException;

  boolean isLocked(UserId userId) throws UserNotFoundException;

  SessionState sessions(UserId userId) throws UserNotFoundException;
}
