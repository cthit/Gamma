package it.chalmers.gamma.signin;

import java.util.Objects;

public record Totp(TotpSecret secret, long lastUsedTimeStep) {
  public Totp {
    Objects.requireNonNull(secret);
  }
}
