package it.chalmers.gamma.registration;

import static it.chalmers.gamma.platform.Tokens.CharacterTypes.*;

import it.chalmers.gamma.platform.Tokens;
import java.time.Duration;
import java.util.Objects;

public record PasswordResetToken(String value) {

  public static final Duration LIFETIME = Duration.ofMinutes(15);

  public PasswordResetToken {
    Objects.requireNonNull(value);
  }

  public static PasswordResetToken generate() {
    return new PasswordResetToken(Tokens.generate(72, UPPERCASE, NUMBERS, LOWERCASE));
  }

  public String hashed() {
    return Tokens.hash(this.value);
  }

  @Override
  public String toString() {
    return "<value redacted>";
  }
}
