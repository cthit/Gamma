package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.Actor.Setup.Reason;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class SignInSetupRecoveryKey {

  private final UserRepository userRepository;
  private final TotpRepository totpRepository;
  private final RecoveryKeyRepository recoveryKeyRepository;

  public SignInSetupRecoveryKey(
      UserRepository userRepository,
      TotpRepository totpRepository,
      RecoveryKeyRepository recoveryKeyRepository) {
    this.userRepository = userRepository;
    this.totpRepository = totpRepository;
    this.recoveryKeyRepository = recoveryKeyRepository;
  }

  public boolean isNeeded(Actor.Setup setup) {
    UserId userId = new UserId(setup.userId());
    boolean required =
        this.totpRepository.isEnabled(userId)
            || !this.userRepository.isEmailRecoveryEnabled(userId);
    return required
        && this.recoveryKeyRepository
            .createdAt(userId)
            .filter(created -> !isUsedKey(setup, created))
            .isEmpty();
  }

  public void retireUsedKey(Actor.Setup setup) {
    UserId userId = new UserId(setup.userId());
    if (this.recoveryKeyRepository
        .createdAt(userId)
        .filter(created -> isUsedKey(setup, created))
        .isPresent()) {
      this.recoveryKeyRepository.delete(userId);
    }
  }

  private static boolean isUsedKey(Actor.Setup setup, Instant created) {
    return setup.setupReason() == Reason.RECOVERY_KEY && created.isBefore(setup.startedAt());
  }
}
