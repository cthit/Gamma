package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.ValidationHelper.*;

import it.chalmers.gamma.platform.ValidationResult;
import it.chalmers.gamma.platform.Validator;
import java.io.Serializable;

public record LastName(String value) implements Serializable {

  public LastName {
    throwIfFailed(new LastNameValidator().validate(value));
  }

  public static final class LastNameValidator implements Validator<String> {

    @Override
    public ValidationResult validate(String value) {
      return withValidators(IS_NOT_EMPTY, SANITIZED_HTML, MAX_LENGTH.apply(50)).validate(value);
    }
  }
}
