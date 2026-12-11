package it.chalmers.gamma.app.signin;

import static it.chalmers.gamma.app.authentication.AccessGuard.isSettingUpSignIn;

import it.chalmers.gamma.app.Facade;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication.Reason;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class SignInSetupFacade extends Facade {

  private static final Logger LOGGER = LoggerFactory.getLogger(SignInSetupFacade.class);

  private final UserRepository userRepository;
  private final AdminRepository adminRepository;
  private final TotpRepository totpRepository;
  private final RecoveryKeyRepository recoveryKeyRepository;
  private final SignInSetupRecoveryKey setupRecoveryKey;
  private final SignInSetupCompletion setupCompletion;
  private final ApplicationEventPublisher events;

  public SignInSetupFacade(
      AccessGuard accessGuard,
      UserRepository userRepository,
      AdminRepository adminRepository,
      TotpRepository totpRepository,
      RecoveryKeyRepository recoveryKeyRepository,
      SignInSetupRecoveryKey setupRecoveryKey,
      SignInSetupCompletion setupCompletion,
      ApplicationEventPublisher events) {
    super(accessGuard);
    this.userRepository = userRepository;
    this.adminRepository = adminRepository;
    this.totpRepository = totpRepository;
    this.recoveryKeyRepository = recoveryKeyRepository;
    this.setupRecoveryKey = setupRecoveryKey;
    this.setupCompletion = setupCompletion;
    this.events = events;
  }

  public SignInSetupDTO getSetup() {
    this.accessGuard.require(isSettingUpSignIn());

    SignInSetupAuthentication setup = currentSetup();
    requireStillAllowed(setup);
    UserId userId = new UserId(setup.userId());
    GammaUser user = this.userRepository.get(userId).orElseThrow();

    boolean hasTotp = this.totpRepository.isEnabled(userId);
    boolean hasPassword = this.userRepository.hasPassword(userId);
    boolean done = this.setupCompletion.isDone(setup);
    boolean needsRecoveryKey = this.setupRecoveryKey.isNeeded(setup);

    boolean canAddPasskey = !(setup.reason() == Reason.EMAIL && hasTotp);

    return new SignInSetupDTO(
        user.cid().value(),
        user.nick().value(),
        setup.reason(),
        hasPassword,
        done,
        canAddPasskey,
        needsRecoveryKey);
  }

  /**
   * Sets the password of the user setting up how they sign in.
   *
   * @return why they set up how they sign in, as the setup that set the password says
   */
  @Transactional
  public Reason setPassword(String newPassword, String confirmPassword)
      throws PasswordsDontMatchException, SetupDoneException, RecoveryKeyFirstException {
    this.accessGuard.require(isSettingUpSignIn());

    if (!newPassword.equals(confirmPassword)) {
      throw new PasswordsDontMatchException();
    }

    SignInSetupAuthentication setup = currentSetup();
    UserId userId = new UserId(setup.userId());
    this.userRepository.lockSignInMethods(userId);
    requireStillAllowed(setup);
    SignInSetupDTO current = getSetup();
    if (current.done()) {
      throw new SetupDoneException();
    }
    if (current.needsRecoveryKey()) {
      throw new RecoveryKeyFirstException();
    }
    this.userRepository.setPassword(userId, new UnencryptedPassword(newPassword));
    this.setupRecoveryKey.retireUsedKey(setup);
    this.events.publishEvent(new SignInChanged(userId, "A password was set for your account."));
    LOGGER.info("User {} set a password while setting up how they sign in", userId.value());
    return setup.reason();
  }

  @Transactional
  public void saveRecoveryKey(RecoveryKey key) throws RecoveryKeyNotNeededException {
    this.accessGuard.require(isSettingUpSignIn());

    SignInSetupAuthentication setup = currentSetup();
    UserId userId = new UserId(setup.userId());
    this.userRepository.lockSignInMethods(userId);
    SignInSetupDTO current = getSetup();
    if (setup.reason() == Reason.EMAIL || current.done() || !current.needsRecoveryKey()) {
      throw new RecoveryKeyNotNeededException();
    }

    this.recoveryKeyRepository.save(userId, key);
    LOGGER.info("User {} saved a new recovery key", userId.value());
  }

  private static SignInSetupAuthentication currentSetup() {
    return (SignInSetupAuthentication) AuthenticationExtractor.getAuthentication();
  }

  private void requireStillAllowed(SignInSetupAuthentication setup) {
    UserId userId = new UserId(setup.userId());
    Optional<Instant> revokedAt = this.userRepository.sessionsRevokedAt(userId);
    if (this.adminRepository.isAdmin(userId)
        || this.userRepository.isLocked(userId)
        || (revokedAt.isPresent() && !setup.startedAt().isAfter(revokedAt.get()))
        || (setup.reason() == Reason.EMAIL
            && !this.userRepository.isEmailRecoveryEnabled(userId))) {
      throw new AccessGuard.AccessDeniedException();
    }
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
