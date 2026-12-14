package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Objects;

public record UserAuthentication(UserId userId, boolean isAdmin)
    implements GammaAuthentication, Actor.SignedIn {
  public UserAuthentication {
    Objects.requireNonNull(userId);
  }
}
