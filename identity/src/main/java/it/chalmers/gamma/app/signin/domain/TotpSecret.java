package it.chalmers.gamma.app.signin.domain;

import java.io.Serializable;
import java.util.Objects;

public record TotpSecret(String value) implements Serializable {
  public TotpSecret {
    Objects.requireNonNull(value);
  }

  @Override
  public String toString() {
    return "<value redacted>";
  }
}
