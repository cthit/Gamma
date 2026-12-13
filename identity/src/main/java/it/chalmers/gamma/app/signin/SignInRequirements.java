package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;

@FunctionalInterface
public interface SignInRequirements {
  Optional<UserSignInMethods> find(UserId user);

  default Optional<UserSignInMethods> of(String name) {
    UserId user;
    try {
      user = UserId.valueOf(name);
    } catch (IllegalArgumentException invalid) {
      return Optional.empty();
    }
    return find(user);
  }

  record UserSignInMethods(
      UserId userId,
      boolean admin,
      boolean hasPassword,
      boolean hasPasskey,
      boolean hasTotp,
      boolean emailRecovery,
      boolean locked,
      SessionState sessions) {
    public SignInState.Requirement requirement(boolean addingPasskey) {
      return SignInState.Requirement.forSession(
          admin, hasPassword, hasTotp, addingPasskey && !hasPasskey);
    }

    public Optional<SignInState.Recovery> recovery() {
      return account().recover(userId);
    }

    public SignInState.Account account() {
      return SignInState.Account.of(admin, locked);
    }
  }
}
