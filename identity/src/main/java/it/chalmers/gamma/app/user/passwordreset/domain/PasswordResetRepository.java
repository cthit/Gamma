package it.chalmers.gamma.app.user.passwordreset.domain;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;

public interface PasswordResetRepository {

  record IssuedToken(PasswordResetToken token, Email email) {}

  IssuedToken createNewToken(Email email) throws UserNotFoundException;

  IssuedToken createNewToken(Cid cid) throws UserNotFoundException;

  IssuedToken createNewToken(UserId userId) throws UserNotFoundException;

  IssuedToken createAdminRecoveryToken(UserId userId) throws UserNotFoundException;

  Optional<UserId> getUserOfValidAdminRecoveryToken(PasswordResetToken token);

  UserId useAdminRecoveryToken(PasswordResetToken token);

  Optional<UserId> getUserOfValidToken(PasswordResetToken token);

  UserId useToken(PasswordResetToken token);

  int removeInvalidPasswordResetTokens();

  class UserNotFoundException extends Exception {}

  class TokenNotFoundRuntimeException extends RuntimeException {}
}
