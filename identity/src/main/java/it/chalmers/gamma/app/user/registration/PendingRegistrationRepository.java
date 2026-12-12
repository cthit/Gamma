package it.chalmers.gamma.app.user.registration;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import java.util.Optional;

public interface PendingRegistrationRepository {

  void save(String id, PendingRegistration pending);

  Optional<PendingRegistration> get(String id);

  void replaceCode(String id, SentCode code);

  void confirmEmail(String id);

  void delete(String id);
}
