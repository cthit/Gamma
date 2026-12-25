package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.ValidationHelper.*;
import static it.chalmers.gamma.platform.ValidationHelper.MAX_LENGTH;

import it.chalmers.gamma.platform.SuccessfulValidation;
import it.chalmers.gamma.platform.ValidationResult;
import it.chalmers.gamma.platform.Validator;

public record UnofficialPostName(String value) {

  public UnofficialPostName {
    throwIfFailed(new UnofficialPostNameValidator().validate(value));
  }

  public static UnofficialPostName none() {
    return new UnofficialPostName(null);
  }

  public static final class UnofficialPostNameValidator implements Validator<String> {

    @Override
    public ValidationResult validate(String value) {
      if (value != null) {
        return withValidators(IS_NOT_EMPTY, SANITIZED_HTML, MAX_LENGTH.apply(50)).validate(value);
      }

      return new SuccessfulValidation();
    }
  }
}
