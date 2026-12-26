package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.matches;

import it.chalmers.gamma.platform.Rule;

/** The name of a group or a super group in links and in the mail system. */
public record Name(String value) {
  public static final Rule RULE =
      all(
          NOT_EMPTY,
          matches(
              "^([0-9a-z\\-]{3,30})$",
              "Must be lowercase letters a - z, '-' and be of length between 3 - 30"));

  public Name {
    RULE.require(value);
  }
}
