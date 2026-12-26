package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.Rule.NOT_NULL;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.matches;
import static it.chalmers.gamma.platform.Rule.that;

import it.chalmers.gamma.platform.Rule;

public record EmailPrefix(String value) {
  public static final Rule RULE =
      all(
          NOT_NULL,
          NO_HTML,
          that(prefix -> prefix.length() <= 20, "Must be at most 20 characters"),
          matches(
              "^$|^(?:\\w+|\\w+\\.\\w+)+$",
              "Email prefix most be letters of a - z, and each word must be seperated by a dot"));

  public EmailPrefix {
    RULE.require(value);
  }

  public static EmailPrefix none() {
    return new EmailPrefix("");
  }
}
