package it.chalmers.gamma.adapter.primary.rpc;

import it.chalmers.gamma.app.validation.FailedValidation;
import it.chalmers.gamma.app.validation.Validator;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;

/**
 * Collects the invalid fields of a request, to be thrown as one {@code invalid_argument} error that
 * the web interface shows next to each field.
 *
 * <pre>{@code
 * new FieldErrors()
 *     .check("nick", new NickValidator(), request.getNick())
 *     .check("firstName", new FirstNameValidator(), request.getFirstName())
 *     .throwIfAny();
 * }</pre>
 */
public final class FieldErrors {

  private final FieldViolations.Builder violations = FieldViolations.newBuilder();

  public <T> FieldErrors check(String field, Validator<T> validator, T value) {
    if (validator.validate(value) instanceof FailedValidation failed) {
      add(field, failed.message());
    }
    return this;
  }

  public FieldErrors add(String field, String message) {
    this.violations.addViolations(
        FieldViolation.newBuilder().setField(field).setMessage(message).build());
    return this;
  }

  public boolean isEmpty() {
    return this.violations.getViolationsCount() == 0;
  }

  public void throwIfAny() {
    if (!isEmpty()) {
      throw RpcException.invalidFields(this.violations.build());
    }
  }
}
