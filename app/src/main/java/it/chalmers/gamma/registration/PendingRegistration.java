package it.chalmers.gamma.registration;

import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.signin.SentCode;
import java.time.Instant;

record PendingRegistration(
    String id,
    String token,
    Email email,
    SentCode code,
    boolean emailConfirmed,
    Instant expiresAt) {

  PendingRegistration withCode(SentCode code) {
    return new PendingRegistration(
        this.id, this.token, this.email, code, this.emailConfirmed, this.expiresAt);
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
