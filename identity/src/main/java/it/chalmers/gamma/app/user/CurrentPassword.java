package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.UserId;

public final class CurrentPassword {
  private CurrentPassword() {}

  public static boolean matches(CredentialRepository users, UserId userId, String candidate) {
    return candidate != null && !candidate.isEmpty() && users.checkPassword(userId, candidate);
  }
}
