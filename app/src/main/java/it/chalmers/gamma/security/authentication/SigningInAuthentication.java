package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Objects;

public record SigningInAuthentication(UserId userId)
    implements GammaAuthentication, Actor.SigningIn {
  public SigningInAuthentication {
    Objects.requireNonNull(userId);
  }
}
