package it.chalmers.gamma.access;

import java.util.Objects;

public record UserAuthentication(UserId userId, boolean isAdmin)
    implements GammaAuthentication, Actor.SignedIn {
  public UserAuthentication {
    Objects.requireNonNull(userId);
  }
}
