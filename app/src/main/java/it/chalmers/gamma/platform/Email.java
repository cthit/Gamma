package it.chalmers.gamma.platform;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.atMost;
import static it.chalmers.gamma.platform.Rule.matches;

public record Email(String value) implements Id<String> {
  public static final Rule RULE =
      all(
          NOT_EMPTY,
          NO_HTML,
          atMost(100),
          matches(
              "^[\\w!#$%&'*+/=?`{|}~^-]+(?:\\.[\\w!#$%&'*+/=?`{|}~^-]+)*@(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,6}$",
              "Does not look like a valid email"));

  public Email {
    RULE.require(value);
  }

  public boolean sameAddress(Email other) {
    return value.equalsIgnoreCase(other.value);
  }
}
