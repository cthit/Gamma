package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;

public final class CurrentPassword {
  private CurrentPassword() {}

  public static boolean matches(UserRepository users, UserId userId, String candidate) {
    UnencryptedPassword password;
    try {
      password = new UnencryptedPassword(candidate);
    } catch (IllegalArgumentException e) {
      // Too short or empty to be a valid password, so it can't be the current one.
      return false;
    }

    return users.checkPassword(userId, password);
  }
}
