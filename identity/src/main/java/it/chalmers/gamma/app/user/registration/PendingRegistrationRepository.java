package it.chalmers.gamma.app.user.registration;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import java.util.Optional;

public interface PendingRegistrationRepository {

  void save(String id, PendingRegistration pending);

  Optional<PendingRegistration> get(String id);

  boolean replaceCode(String id, SentCode expected, SentCode replacement);

  boolean confirmEmail(String id, SentCode expected);

  void delete(String id);
}
