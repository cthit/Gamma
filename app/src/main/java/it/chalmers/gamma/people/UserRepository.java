package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.people.UnencryptedPassword;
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

  class UserNotFoundException extends Refusal {
    public UserNotFoundException() {
      super(Kind.NOT_FOUND, "The user was not found.");
    }
  }

  class UserAlreadyExistsException extends RuntimeException {}

  class CidAlreadyInUseException extends Exception {}

  class EmailAlreadyInUseException extends RuntimeException {}

  class EmailChangedException extends Exception {}
}
