package it.chalmers.gamma.access;

import java.util.Objects;

public record SigningInAuthentication(UserId userId)
    implements GammaAuthentication, Actor.SigningIn {
  public SigningInAuthentication {
    Objects.requireNonNull(userId);
  }
}
