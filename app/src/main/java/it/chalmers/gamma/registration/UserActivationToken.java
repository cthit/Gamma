package it.chalmers.gamma.registration;

import static it.chalmers.gamma.platform.Tokens.CharacterTypes.*;

import it.chalmers.gamma.platform.Tokens;
import java.util.Objects;

public record UserActivationToken(String value) {

  public UserActivationToken {
    Objects.requireNonNull(value);
  }

  public static UserActivationToken generate() {
    return new UserActivationToken(Tokens.generate(72, UPPERCASE, NUMBERS, LOWERCASE));
  }

  public String hashed() {
    return Tokens.hash(this.value);
  }

  @Override
  public String toString() {
    return "<value redacted>";
  }
}
