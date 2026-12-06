package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.common.Email;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface UserRepository {

  /** Authentication-state check without loading a profile or applying profile read permissions. */
  boolean isActive(UserId userId);

  void create(GammaUser user, UnencryptedPassword password)
      throws UserAlreadyExistsException, CidAlreadyInUseException, EmailAlreadyInUseException;

  /** Like {@link #create}, for a password that was hashed earlier. The hash may be null. */
  void createWithPasswordHash(GammaUser user, PasswordHash passwordHash)
      throws UserAlreadyExistsException, CidAlreadyInUseException, EmailAlreadyInUseException;

  void save(GammaUser user);

  void delete(UserId userId) throws UserNotFoundException;

  void lockForUpdate(UserId userId);

  List<GammaUser> getAll();

  Optional<GammaUser> get(UserId userId);

  Optional<GammaUser> get(Cid cid);

  Optional<GammaUser> get(Email email);

  Optional<UserId> findId(Cid cid);

  Optional<UserId> findId(Email email);

  boolean checkPassword(UserId userId, UnencryptedPassword password) throws UserNotFoundException;

  void setPassword(UserId userId, UnencryptedPassword newPassword) throws UserNotFoundException;

  boolean hasPassword(UserId userId) throws UserNotFoundException;

  void removePassword(UserId userId) throws UserNotFoundException;

  void lockSignInMethods(UserId userId) throws UserNotFoundException;

  boolean isLocked(UserId userId) throws UserNotFoundException;

  Optional<Instant> sessionsRevokedAt(UserId userId) throws UserNotFoundException;

  void revokeSessions(UserId userId) throws UserNotFoundException;

  boolean isEmailRecoveryEnabled(UserId userId) throws UserNotFoundException;

  void setEmailRecoveryEnabled(UserId userId, boolean enabled) throws UserNotFoundException;

  boolean emailRecoveryRequiresVerification(UserId userId) throws UserNotFoundException;

  void requireEmailRecoveryVerification(UserId userId) throws UserNotFoundException;

  void confirmRecoveryEmail(UserId userId) throws UserNotFoundException;

  void acceptUserAgreement(UserId userId) throws UserNotFoundException;

  /**
   * Locking also revokes the user's current sessions, so that they stay signed out after being
   * unlocked.
   */
  void setLocked(UserId userId, boolean locked) throws UserNotFoundException;

  /**
   * Changes the email, but only if it is still the given current email. This way a change that was
   * decided on from an older email can't overwrite one made since.
   */
  void setEmail(UserId userId, Email currentEmail, Email newEmail)
      throws UserNotFoundException, EmailAlreadyInUseException, EmailChangedException;

  class UserNotFoundException extends RuntimeException {}

  /** A user with the given id already exists. Use save instead. */
  class UserAlreadyExistsException extends RuntimeException {}

  class CidAlreadyInUseException extends Exception {}

  class EmailAlreadyInUseException extends Exception {}

  /** The email is no longer the one that was expected. */
  class EmailChangedException extends Exception {}
}
