package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.ValidationHelper.*;

import it.chalmers.gamma.platform.ValidationResult;
import it.chalmers.gamma.platform.Validator;
import java.util.regex.Pattern;

public record Name(String value) {

  public Name {
    throwIfFailed(new NameValidator().validate(value));
  }

  public static final class NameValidator implements Validator<String> {

    private static final Pattern namePattern = Pattern.compile("^([0-9a-z\\-]{3,30})$");

    @Override
    public ValidationResult validate(String value) {
      return withValidators(
              IS_NOT_EMPTY,
              MATCHES_REGEX.apply(
                  new RegexMatcher(
                      namePattern,
                      "Must be lowercase letters a - z, '-' and be of length between 3 - 30")))
          .validate(value);
    }
  }
}
