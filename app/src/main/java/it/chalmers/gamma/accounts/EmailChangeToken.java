package it.chalmers.gamma.accounts;

import static it.chalmers.gamma.platform.Tokens.CharacterTypes.*;

import it.chalmers.gamma.platform.Tokens;
import java.util.Objects;

public record EmailChangeToken(String value) {

  public EmailChangeToken {
    Objects.requireNonNull(value);
  }

  public static EmailChangeToken generate() {
    return new EmailChangeToken(Tokens.generate(72, UPPERCASE, NUMBERS, LOWERCASE));
  }

  public String hashed() {
    return Tokens.hash(this.value);
  }

  @Override
  public String toString() {
    return "<value redacted>";
  }
}
