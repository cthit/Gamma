package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.matches;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Rule;

public record AuthorityName(String value) implements Id<String> {
  public static final Rule RULE =
      all(
          NOT_EMPTY,
          matches(
              "^([0-9a-z]{2,30})$",
              "Authority name must only contain lowercase letters a-z and digits 0-9, and be between"
                  + " 2 and 30 characters long"));

  public AuthorityName {
    RULE.require(value);
  }

  public static AuthorityName valueOf(String name) {
    return new AuthorityName(name);
  }
}
