package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.between;

import it.chalmers.gamma.platform.Rule;

/** What a client or an API key may be called. A client gives its name to its API key. */
final class CredentialNames {
  static final Rule RULE = all(NOT_EMPTY, NO_HTML, between(2, 30));

  private CredentialNames() {}
}
