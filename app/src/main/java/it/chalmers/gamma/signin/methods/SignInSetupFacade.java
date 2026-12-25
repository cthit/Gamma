package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.SignInSetupAuthentication.Reason;
import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.signin.CredentialRepository;
import it.chalmers.gamma.signin.RecoveryKey;
import it.chalmers.gamma.signin.RecoveryKeyRepository;
import it.chalmers.gamma.signin.SignInChanged;
import it.chalmers.gamma.signin.SignInState;
import it.chalmers.gamma.people.UnencryptedPassword;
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
    SignInSetupAuthentication setup = accessGuard.requireSetup();

    var current = requireProgress(setup);
    var user =
        profiles
            .setupProfile(new UserId(setup.userId()))
            .orElseThrow(AccessGuard.AccessDeniedException::new);
    return new SignInSetupDTO(
        user.cid(),
        user.nick(),
        setup.reason(),
        current.hasPassword(),
        current.done(),
        current.canAddPasskey(),
        current.needsRecoveryKey());
  }

  private SignInSetup.Progress requireProgress(SignInSetupAuthentication setup) {
    return signInSetup.progress(setup).orElseThrow(AccessGuard.AccessDeniedException::new);
  }

  @Transactional
  public Optional<SessionStart> setPassword(String newPassword, String confirmPassword)
      throws PasswordsDontMatchException, SetupDoneException, RecoveryKeyFirstException {
    SignInSetupAuthentication setup = accessGuard.requireSetup();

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
    return switch (setup.reason()) {
      case ADMIN_RECOVERY, RECOVERY_KEY ->
          Optional.of(new SessionStart(userId, Instant.now(), setup.generation()));
      case NEW_ACCOUNT, EMAIL -> Optional.empty();
    };
  }

  @Transactional
  public void saveRecoveryKey(RecoveryKey key) throws RecoveryKeyNotNeededException {
    SignInSetupAuthentication setup = accessGuard.requireSetup();

    UserId userId = new UserId(setup.userId());
    this.credentials.lockSignInMethods(userId);
    var current = requireProgress(setup);
    if (setup.reason() == Reason.EMAIL || current.step().saveKey().isEmpty()) {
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
