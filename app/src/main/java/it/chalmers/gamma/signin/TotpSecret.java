package it.chalmers.gamma.signin;

import java.io.Serializable;
import java.util.Objects;

/** What an authenticator app and Gamma share, in base 32. It is stored encrypted. */
public record TotpSecret(String value) implements Serializable {

  public TotpSecret {
    Objects.requireNonNull(value);
  }

  /** Must not end up in a log. */
  @Override
  public String toString() {
    return "<value redacted>";
  }
}
