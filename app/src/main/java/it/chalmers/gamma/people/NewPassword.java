package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.atLeast;
import static it.chalmers.gamma.platform.Rule.that;

import it.chalmers.gamma.platform.Rule;
import java.nio.charset.StandardCharsets;

/** A password that someone chose, as they typed it, and that is good enough to use. */
public record NewPassword(String value) {
  /** bcrypt ignores everything after this. */
  private static final int BCRYPT_MAX_BYTES = 72;

  public static final Rule RULE =
      all(
          NOT_EMPTY,
          atLeast(12),
          that(
              password -> password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES,
              "Must be at most " + BCRYPT_MAX_BYTES + " bytes"));

  public NewPassword {
    RULE.require(value);
  }

  @Override
  public String toString() {
    return "NewPassword[redacted]";
  }
}
