package it.chalmers.gamma.mail;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What a mailed link or code is for. Only the newest one of a flow to the same owner is delivered.
 *
 * @param owner who it is for, such as the id of a user
 * @param attempt set when the same mail can be asked for twice, and should be sent once
 */
public record Challenge(Flow flow, String owner, @Nullable String attempt) {

  /** The names are part of the ids of mail that waits in the database. */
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
