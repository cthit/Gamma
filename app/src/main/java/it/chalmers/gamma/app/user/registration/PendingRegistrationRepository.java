package it.chalmers.gamma.app.user.registration;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import java.util.Optional;

/** Keeps pending registrations until their {@link PendingRegistration#expiresAt()}, no longer. */
public interface PendingRegistrationRepository {

  void save(String id, PendingRegistration pending);

  /** Empty once the registration has been deleted or has expired. */
  Optional<PendingRegistration> get(String id);

  /** Does nothing if the registration has been deleted or has expired. */
  void replaceCode(String id, SentCode code);

  /** Does nothing if the registration has been deleted or has expired. */
  void confirmEmail(String id);

  void delete(String id);
}
