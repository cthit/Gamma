package it.chalmers.gamma.adapter.primary.rpc.clients;

import it.chalmers.gamma.app.common.PrettyName.PrettyNameValidator;
import it.chalmers.gamma.app.validation.ValidationHelper;
import it.chalmers.gamma.app.validation.Validator;

final class CredentialNames {

  static final Validator<String> VALIDATOR =
      ValidationHelper.withValidators(
          new PrettyNameValidator(),
          name -> ValidationHelper.result(name.length() <= 30, "Must be between 2 and 30"));

  private CredentialNames() {}
}
