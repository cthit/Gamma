package it.chalmers.gamma.registration;

import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.signin.EmailSignInCodes.SentCode;
import java.time.Instant;

/**
 * What is known about someone who is registering and has typed an address.
 *
 * @param id a secret that only the session of their browser has
 * @param token of the link they followed
 * @param code the last one that was mailed to the address
 */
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

  /** Without the secrets and the address. */
  @Override
  public String toString() {
    return "PendingRegistration[emailConfirmed="
        + this.emailConfirmed
        + ", expiresAt="
        + this.expiresAt
        + "]";
  }
}
