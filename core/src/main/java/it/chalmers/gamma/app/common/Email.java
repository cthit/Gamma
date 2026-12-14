package it.chalmers.gamma.app.common;

import static it.chalmers.gamma.app.validation.ValidationHelper.*;

import it.chalmers.gamma.app.validation.ValidationResult;
import it.chalmers.gamma.app.validation.Validator;
import java.io.Serializable;
import java.util.regex.Pattern;

public record Email(String value) implements UserIdentifier, Serializable {

  public Email {
    throwIfFailed(new EmailValidator().validate(value));
  }

  public boolean sameAddress(Email other) {
    return value.equalsIgnoreCase(other.value);
  }

  public static class EmailValidator implements Validator<String> {

    private static final Pattern emailPattern =
        Pattern.compile(
            "^[\\w!#$%&'*+/=?`{|}~^-]+(?:\\.[\\w!#$%&'*+/=?`{|}~^-]+)*@(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,6}$");

    @Override
    public ValidationResult validate(String value) {
      return withValidators(
              IS_NOT_EMPTY,
              SANITIZED_HTML,
              MAX_LENGTH.apply(100),
              MATCHES_REGEX.apply(
                  new RegexMatcher(emailPattern, "Does not look like a valid email")))
          .validate(value);
    }
  }
}
