package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.ValidationHelper.*;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.ValidationResult;
import it.chalmers.gamma.platform.Validator;
import java.util.regex.Pattern;

public record AuthorityName(String value) implements Id<String> {

  public AuthorityName {
    throwIfFailed(new AuthorityNameValidator().validate(value));
  }

  public static AuthorityName valueOf(String name) {
    return new AuthorityName(name);
  }

  public static final class AuthorityNameValidator implements Validator<String> {

    private static final Pattern authorityNamePattern = Pattern.compile("^([0-9a-z]{2,30})$");

    @Override
    public ValidationResult validate(String value) {
      return withValidators(
              IS_NOT_EMPTY,
              MATCHES_REGEX.apply(
                  new RegexMatcher(
                      authorityNamePattern,
                      "Authority name must only contain lowercase letters a-z and digits 0-9, and be between 2 and 30 characters long")))
          .validate(value);
    }
  }
}
