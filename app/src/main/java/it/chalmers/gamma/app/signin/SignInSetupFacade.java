package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.Actor.Setup.Reason;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignInSetupFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(SignInSetupFacade.class);

  public record Profile(String cid, String nick) {}

  @FunctionalInterface
  public interface Profiles {
    Optional<Profile> setupProfile(UserId user);
  }

  private final AccessGuard accessGuard;
  private final Profiles profiles;
  private final CredentialRepository credentials;
  private final RecoveryKeyRepository recoveryKeyRepository;
  private final SignInSetup signInSetup;
  private final ApplicationEventPublisher events;

  public SignInSetupFacade(
      AccessGuard accessGuard,
      Profiles profiles,
      CredentialRepository credentials,
      RecoveryKeyRepository recoveryKeyRepository,
      SignInSetup signInSetup,
      ApplicationEventPublisher events) {
    this.accessGuard = accessGuard;
    this.profiles = profiles;
    this.credentials = credentials;
    this.recoveryKeyRepository = recoveryKeyRepository;
    this.signInSetup = signInSetup;
    this.events = events;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public SignInSetupDTO getSetup() {
    Actor.Setup setup = accessGuard.requireSetup();

    var current = requireProgress(setup);
    var user =
        profiles
            .setupProfile(new UserId(setup.userId()))
            .orElseThrow(AccessGuard.AccessDeniedException::new);
    return new SignInSetupDTO(
        user.cid(),
        user.nick(),
        setup.setupReason(),
        current.hasPassword(),
        current.done(),
        current.canAddPasskey(),
        current.needsRecoveryKey());
  }

  private SignInSetup.Progress requireProgress(Actor.Setup setup) {
    return signInSetup.progress(setup).orElseThrow(AccessGuard.AccessDeniedException::new);
  }

  @Transactional
  public Optional<SessionStart> setPassword(String newPassword, String confirmPassword)
      throws PasswordsDontMatchException, SetupDoneException, RecoveryKeyFirstException {
    Actor.Setup setup = accessGuard.requireSetup();

    if (!newPassword.equals(confirmPassword)) {
      throw new PasswordsDontMatchException();
    }

    UserId userId = new UserId(setup.userId());
    this.credentials.lockSignInMethods(userId);
    var current = requireProgress(setup);
    if (current.step() == SignInState.Setup.COMPLETE) {
      throw new SetupDoneException();
    }
    if (!current.step().canSetPassword()) {
      throw new RecoveryKeyFirstException();
    }
    this.credentials.setPassword(userId, new UnencryptedPassword(newPassword));
    this.signInSetup.retireUsedKey(setup);
    this.events.publishEvent(new SignInChanged(userId, "A password was set for your account."));
    LOGGER.info("User {} set a password while setting up how they sign in", userId.value());
    return switch (setup.setupReason()) {
      case ADMIN_RECOVERY, RECOVERY_KEY ->
          Optional.of(new SessionStart(userId, Instant.now(), setup.generation()));
      case NEW_ACCOUNT, EMAIL -> Optional.empty();
    };
  }

  @Transactional
  public void saveRecoveryKey(RecoveryKey key) throws RecoveryKeyNotNeededException {
    Actor.Setup setup = accessGuard.requireSetup();

    UserId userId = new UserId(setup.userId());
    this.credentials.lockSignInMethods(userId);
    var current = requireProgress(setup);
    if (setup.setupReason() == Reason.EMAIL || current.step().saveKey().isEmpty()) {
      throw new RecoveryKeyNotNeededException();
    }

    this.recoveryKeyRepository.save(userId, key);
    LOGGER.info("User {} saved a new recovery key", userId.value());
  }

  public record SignInSetupDTO(
      String cid,
      String nick,
      Reason reason,
      boolean hasPassword,
      boolean done,
      boolean canAddPasskey,
      boolean needsRecoveryKey) {}

  public static final class RecoveryKeyNotNeededException extends Exception {}

  public static final class SetupDoneException extends Exception {}

  public static final class RecoveryKeyFirstException extends Exception {}

  public static final class PasswordsDontMatchException extends Exception {}
}
