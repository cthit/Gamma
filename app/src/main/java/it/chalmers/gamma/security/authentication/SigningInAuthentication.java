package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.Objects;

public record SigningInAuthentication(GammaUser gammaUser)
    implements GammaAuthentication, Actor.SigningIn {
  public SigningInAuthentication {
    Objects.requireNonNull(gammaUser);
  }
}
