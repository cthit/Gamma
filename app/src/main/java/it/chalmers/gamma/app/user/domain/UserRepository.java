package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.image.domain.ImageUri;
import java.util.Optional;

public interface UserRepository extends AccountLookup, Accounts {

  void create(GammaUser user, UnencryptedPassword password)
      throws UserAlreadyExistsException, CidAlreadyInUseException, EmailAlreadyInUseException;

  void save(GammaUser user) throws EmailAlreadyInUseException;

  void setAvatar(UserId userId, ImageUri avatar);

  void removeAvatar(UserId userId);

  void delete(UserId userId) throws UserNotFoundException;

  boolean hasMultipleAccounts();

  Optional<GammaUser> lockForChange(UserId userId);

  void acceptUserAgreement(UserId userId) throws UserNotFoundException;

  void setEmail(UserId userId, Email currentEmail, Email newEmail)
      throws UserNotFoundException, EmailAlreadyInUseException, EmailChangedException;

  class UserNotFoundException extends RuntimeException {}

  class UserAlreadyExistsException extends RuntimeException {}

  class CidAlreadyInUseException extends Exception {}

  class EmailAlreadyInUseException extends RuntimeException {}

  class EmailChangedException extends Exception {}
}
