package it.chalmers.gamma.app.user.domain;

import java.io.Serializable;
import java.util.Objects;

/** A password that has already been hashed with the password encoder. */
public record PasswordHash(String value) implements Serializable {

  public PasswordHash {
    Objects.requireNonNull(value);
  }

  @Override
  public String toString() {
    return "<value redacted>";
  }
}
