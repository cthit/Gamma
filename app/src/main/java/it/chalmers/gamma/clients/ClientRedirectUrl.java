package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.ValidationHelper.*;

import it.chalmers.gamma.platform.ValidationResult;
import it.chalmers.gamma.platform.Validator;

public record ClientRedirectUrl(String value) {

  public ClientRedirectUrl {
    throwIfFailed(new ClientRedirectUrlValidator().validate(value));
  }

  public static final class ClientRedirectUrlValidator implements Validator<String> {

    @Override
    public ValidationResult validate(String value) {
      return withValidators(IS_NOT_EMPTY, SANITIZED_HTML).validate(value);
    }
  }
}
