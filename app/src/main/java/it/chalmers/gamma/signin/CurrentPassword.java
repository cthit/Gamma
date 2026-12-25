package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;

public final class CurrentPassword {
  private CurrentPassword() {}

  public static boolean matches(CredentialRepository users, UserId userId, String candidate) {
    return candidate != null && !candidate.isEmpty() && users.checkPassword(userId, candidate);
  }
}
