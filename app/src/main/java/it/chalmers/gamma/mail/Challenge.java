package it.chalmers.gamma.mail;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

public record Challenge(Flow flow, String owner, @Nullable String attempt) {

  public enum Flow {
    ACTIVATION,
    PASSWORD_RESET,
    EMAIL_CHANGE,
    REGISTRATION,
    SIGN_IN
  }

  public Challenge(Flow flow, String owner) {
    this(flow, owner, null);
  }

  public Challenge {
    Objects.requireNonNull(flow);
    if (owner.isBlank()) throw new IllegalArgumentException("Expected an owner");
    if (attempt != null && attempt.isBlank())
      throw new IllegalArgumentException("Expected an attempt");
  }

  @Override
  public String toString() {
    return "Challenge[" + this.flow + "]";
  }
}
