package it.chalmers.gamma.signin;
import it.chalmers.gamma.people.UnencryptedPassword;


import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AccountStatus;
import it.chalmers.gamma.people.UserRepository.UserNotFoundException;

public interface CredentialRepository extends AccountStatus {
  boolean checkPassword(UserId userId, String candidate) throws UserNotFoundException;

  void setPassword(UserId userId, UnencryptedPassword newPassword) throws UserNotFoundException;

  boolean hasPassword(UserId userId) throws UserNotFoundException;

  void removePassword(UserId userId) throws UserNotFoundException;

  SessionStart revokeSessions(UserId userId) throws UserNotFoundException;

  void setLocked(UserId userId, boolean locked) throws UserNotFoundException;
}
