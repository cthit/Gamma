package it.chalmers.gamma.app.user.domain;

@FunctionalInterface
public interface AccountLock {
  void lockForUpdate(UserId user);
}
