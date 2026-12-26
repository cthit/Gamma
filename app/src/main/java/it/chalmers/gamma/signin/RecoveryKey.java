package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.Tokens;
import java.io.Serializable;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Objects;

/**
 * A long random text that someone writes down, and that lets them back in if they lose everything
 * else.
 */
public record RecoveryKey(String value) implements Serializable {

  private static final int LENGTH = 64;

  /** Without letters that look like a digit or another letter. */
  private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

  private static final SecureRandom RANDOM = new SecureRandom();

  public RecoveryKey {
    Objects.requireNonNull(value);
  }

  public static RecoveryKey generate() {
    var key = new StringBuilder(LENGTH);
    for (int i = 0; i < LENGTH; i++) {
      key.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
    }
    return new RecoveryKey(key.toString());
  }

  /**
   * What someone meant: letters that are not in the alphabet are read as the digit they resemble.
   */
  public static RecoveryKey parse(String typed) {
    var key = new StringBuilder(LENGTH);
    for (char character : typed.toUpperCase(Locale.ROOT).toCharArray()) {
      char meant =
          switch (character) {
            case 'O' -> '0';
            case 'I', 'L' -> '1';
            default -> character;
          };
      if (ALPHABET.indexOf(meant) >= 0) key.append(meant);
    }
    return new RecoveryKey(key.toString());
  }

  boolean isWellFormed() {
    return this.value.length() == LENGTH;
  }

  /** In groups of four, as it is shown. */
  public String formatted() {
    return String.join(" ", this.value.split("(?<=\\G.{4})"));
  }

  String hashed() {
    return Tokens.hash(this.value);
  }

  /** Must not end up in a log. */
  @Override
  public String toString() {
    return "<value redacted>";
  }
}
