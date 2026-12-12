package it.chalmers.gamma.app.user.registration;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import java.time.Instant;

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
