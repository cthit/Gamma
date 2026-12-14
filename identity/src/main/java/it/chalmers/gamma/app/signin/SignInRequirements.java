package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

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

    public List<List<SignInState.Factor>> accepts(
        boolean addingPasskey, Set<SignInState.Factor> shown) {
      return requirement(addingPasskey).accepts(hasPasskey, shown);
    }

    public Optional<SignInState.Recovery> recovery() {
      return account().recover(userId);
    }

    public SignInState.Account account() {
      return SignInState.Account.of(admin, locked);
    }
  }
}
