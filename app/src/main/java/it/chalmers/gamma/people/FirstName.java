package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.ValidationHelper.*;

import it.chalmers.gamma.platform.ValidationResult;
import it.chalmers.gamma.platform.Validator;
import java.io.Serializable;

public record FirstName(String value) implements Serializable {

  public FirstName {
    throwIfFailed(new FirstNameValidator().validate(value));
  }

  public static final class FirstNameValidator implements Validator<String> {

    @Override
    public ValidationResult validate(String value) {
      return withValidators(IS_NOT_EMPTY, SANITIZED_HTML, MAX_LENGTH.apply(50)).validate(value);
    }
  }
}
