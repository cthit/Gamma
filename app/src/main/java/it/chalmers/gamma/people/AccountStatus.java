package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.UserRepository.UserNotFoundException;

public interface AccountStatus extends AccountLock {
  void lockSignInMethods(UserId userId) throws UserNotFoundException;

  boolean isLocked(UserId userId) throws UserNotFoundException;

  SessionState sessions(UserId userId) throws UserNotFoundException;
}
