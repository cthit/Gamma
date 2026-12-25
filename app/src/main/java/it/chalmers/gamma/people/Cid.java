package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.ValidationHelper.*;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.ValidationResult;
import it.chalmers.gamma.platform.Validator;
import java.io.Serializable;
import java.util.regex.Pattern;

public record Cid(String value) implements Id<String>, UserIdentifier, Serializable {

  public Cid {
    throwIfFailed(new CidValidator().validate(value));
  }

  public static Cid valueOf(String cid) {
    return new Cid(cid);
  }

  public static final class CidValidator implements Validator<String> {

    private static final Pattern namePattern = Pattern.compile("^([a-z]{4,12})$");

    @Override
    public ValidationResult validate(String value) {
      return withValidators(
              IS_NOT_EMPTY,
              MATCHES_REGEX.apply(
                  new RegexMatcher(
                      namePattern,
                      "Cid length must be between 4 and 12, and only have letters between a - z")))
          .validate(value);
    }
  }
}
