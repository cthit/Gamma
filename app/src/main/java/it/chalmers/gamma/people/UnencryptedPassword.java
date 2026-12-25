package it.chalmers.gamma.people;


import static it.chalmers.gamma.platform.ValidationHelper.*;

import it.chalmers.gamma.platform.ValidationResult;
import it.chalmers.gamma.platform.Validator;
import java.nio.charset.StandardCharsets;

public record UnencryptedPassword(String value) {

  public UnencryptedPassword {
    throwIfFailed(new UnencryptedPasswordValidator().validate(value));
  }

  public static final int MAX_BYTES = 72;

  public static class UnencryptedPasswordValidator implements Validator<String> {

    @Override
    public ValidationResult validate(String value) {
      return withValidators(
              IS_NOT_EMPTY,
              MIN_LENGTH.apply(12),
              password ->
                  result(
                      password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES,
                      "Must be at most " + MAX_BYTES + " bytes"))
          .validate(value);
    }
  }
}
