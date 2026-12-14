package it.chalmers.gamma.adapter.primary.rpc.clients;

import static it.chalmers.gamma.app.validation.ValidationHelper.BETWEEN_LENGTH;
import static it.chalmers.gamma.app.validation.ValidationHelper.IS_NOT_EMPTY;
import static it.chalmers.gamma.app.validation.ValidationHelper.SANITIZED_HTML;
import static it.chalmers.gamma.app.validation.ValidationHelper.withValidators;

import it.chalmers.gamma.app.validation.Validator;

final class CredentialNames {

  static final Validator<String> VALIDATOR =
      withValidators(IS_NOT_EMPTY, SANITIZED_HTML, BETWEEN_LENGTH.apply(2, 30));

  private CredentialNames() {}
}
