package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;

import it.chalmers.gamma.platform.Rule;

public record ClientRedirectUrl(String value) {
  public static final Rule RULE = all(NOT_EMPTY, NO_HTML);

  public ClientRedirectUrl {
    RULE.require(value);
  }
}
