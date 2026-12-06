package it.chalmers.gamma.app.user.registration;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.user.domain.PasswordHash;
import java.time.Instant;

/**
 * A filled in registration form that waits for the code mailed to its email. It is deleted when the
 * account is created, the registration is given up, or at {@code expiresAt} at the latest.
 */
public record PendingRegistration(
    String token,
    RegistrationDetails details,
    PasswordHash passwordHash,
    SentCode code,
    Instant expiresAt) {

  public boolean withPassword() {
    return this.passwordHash != null;
  }

  public PendingRegistration withCode(SentCode code) {
    return new PendingRegistration(
        this.token, this.details, this.passwordHash, code, this.expiresAt);
  }

  @Override
  public String toString() {
    return "PendingRegistration[code=" + this.code + ", expiresAt=" + this.expiresAt + "]";
  }

  /** What the registration form gave, apart from the password. */
  public record RegistrationDetails(
      String nick,
      String firstName,
      String lastName,
      String email,
      int acceptanceYear,
      String language) {

    @Override
    public String toString() {
      return "RegistrationDetails[<redacted>]";
    }
  }
}
