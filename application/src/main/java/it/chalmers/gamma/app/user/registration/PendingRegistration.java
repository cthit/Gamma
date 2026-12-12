package it.chalmers.gamma.app.user.registration;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import java.time.Instant;

/**
 * A registration that has been given an email, and waits for the code mailed to it or, once the
 * email is confirmed, for the rest of the account's details. Only the email is kept: the details
 * and the password are given in the same request that creates the account. It is deleted when the
 * account is created, the registration is given up, or at {@code expiresAt} at the latest.
 */
public record PendingRegistration(
    String token, String email, SentCode code, boolean emailConfirmed, Instant expiresAt) {

  public PendingRegistration withCode(SentCode code) {
    return new PendingRegistration(
        this.token, this.email, code, this.emailConfirmed, this.expiresAt);
  }

  public PendingRegistration withEmailConfirmed() {
    return new PendingRegistration(this.token, this.email, this.code, true, this.expiresAt);
  }

  @Override
  public String toString() {
    return "PendingRegistration[emailConfirmed="
        + this.emailConfirmed
        + ", expiresAt="
        + this.expiresAt
        + "]";
  }
}
