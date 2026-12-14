package it.chalmers.gamma.app.user.passwordreset.domain;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;

public interface PasswordResetRepository {

  enum Purpose {
    EMAIL,
    ADMIN_RECOVERY
  }

  record Recipient(Email email, boolean locked, boolean admin, boolean emailRecovery) {
    public boolean accepts(Optional<Email> expected) {
      return !locked && !admin && emailRecovery && expected.map(email::sameAddress).orElse(true);
    }
  }

  Optional<Recipient> recipient(UserId id);

  void issue(UserId user, PasswordResetToken token, Purpose purpose);

  Optional<UserId> getUserOfValidAdminRecoveryToken(PasswordResetToken token);

  UserId useAdminRecoveryToken(PasswordResetToken token);

  Optional<UserId> getUserOfValidToken(PasswordResetToken token);

  UserId useToken(PasswordResetToken token);

  void withdraw(UserId user);

  int removeInvalidPasswordResetTokens();

  class TokenNotFoundRuntimeException extends RuntimeException {}
}
