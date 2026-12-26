package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.atMost;

import it.chalmers.gamma.platform.Rule;

public record UnofficialPostName(String value) {
  public static final Rule RULE =
      name -> name == null ? null : all(NOT_EMPTY, NO_HTML, atMost(50)).problemWith(name);

  public UnofficialPostName {
    RULE.require(value);
  }

  public static UnofficialPostName none() {
    return new UnofficialPostName(null);
  }
}
