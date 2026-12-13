package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.Actor.Setup.Reason;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class SignInSetup {
  private final SignInRequirements requirements;
  private final RecoveryKeyRepository keys;

  public SignInSetup(SignInRequirements requirements, RecoveryKeyRepository keys) {
    this.requirements = requirements;
    this.keys = keys;
  }

  public record Progress(
      boolean hasPassword, boolean done, boolean canAddPasskey, boolean needsRecoveryKey) {
    public SignInState.Setup step() {
      return SignInState.Setup.resume(done, needsRecoveryKey, !canAddPasskey);
    }
  }

  private Optional<UserSignInMethods> eligible(Actor.Setup setup) {
    if (setup.isExpired()) return Optional.empty();
    return requirements
        .find(new UserId(setup.userId()))
        .filter(user -> !user.admin() && !user.locked())
        .filter(user -> user.sessions().accepts(setup.generation(), setup.startedAt()))
        .filter(user -> setup.setupReason() != Reason.EMAIL || user.emailRecovery());
  }

  public boolean isAllowed(Actor.Setup setup) {
    return eligible(setup).isPresent();
  }

  public Optional<Progress> progress(Actor.Setup setup) {
    return eligible(setup)
        .map(user -> {
          boolean needsKey =
              SignInState.needsRecoveryKey(user.hasTotp(), user.emailRecovery())
                  && keys.issued(user.userId()).filter(key -> !usedForSetup(setup, key)).isEmpty();
          return new Progress(
              user.hasPassword(),
              user.hasPassword() || user.hasPasskey(),
              setup.setupReason() != Reason.EMAIL || !user.hasTotp(),
              needsKey);
        });
  }

  public void retireUsedKey(Actor.Setup setup) {
    if (setup.setupReason() != Reason.RECOVERY_KEY) return;
    var id = new UserId(setup.userId());
    if (keys.issued(id).filter(key -> usedForSetup(setup, key)).isPresent()) keys.delete(id);
  }

  private static boolean usedForSetup(Actor.Setup setup, RecoveryKeyRepository.Issued key) {
    if (setup.setupReason() != Reason.RECOVERY_KEY) return false;
    return setup.generation() == 0
        ? key.createdAt().isBefore(setup.startedAt())
        : key.generation() != setup.generation();
  }
}
