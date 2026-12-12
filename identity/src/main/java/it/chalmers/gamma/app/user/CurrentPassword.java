package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;

public final class CurrentPassword {
  private CurrentPassword() {}

  public static boolean matches(UserRepository users, UserId userId, String candidate) {
    return candidate != null && !candidate.isEmpty() && users.checkPassword(userId, candidate);
  }
}
