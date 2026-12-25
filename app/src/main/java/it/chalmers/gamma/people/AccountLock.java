package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;

@FunctionalInterface
public interface AccountLock {
  void lockForUpdate(UserId user);
}
