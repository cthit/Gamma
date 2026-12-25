package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.ValidationHelper.BETWEEN_LENGTH;
import static it.chalmers.gamma.platform.ValidationHelper.IS_NOT_EMPTY;
import static it.chalmers.gamma.platform.ValidationHelper.SANITIZED_HTML;
import static it.chalmers.gamma.platform.ValidationHelper.withValidators;

import it.chalmers.gamma.platform.Validator;

final class CredentialNames {

  static final Validator<String> VALIDATOR =
      withValidators(IS_NOT_EMPTY, SANITIZED_HTML, BETWEEN_LENGTH.apply(2, 30));

  private CredentialNames() {}
}
