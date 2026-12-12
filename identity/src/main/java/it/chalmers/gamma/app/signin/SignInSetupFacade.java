package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.Actor.Setup.Reason;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignInSetupFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(SignInSetupFacade.class);

  private final AccessGuard accessGuard;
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
    this.accessGuard = accessGuard;
    this.userRepository = userRepository;
    this.adminRepository = adminRepository;
    this.totpRepository = totpRepository;
    this.recoveryKeyRepository = recoveryKeyRepository;
    this.setupRecoveryKey = setupRecoveryKey;
    this.setupCompletion = setupCompletion;
    this.events = events;
  }

  public SignInSetupDTO getSetup() {
    Actor.Setup setup = accessGuard.requireSetup();

    requireStillAllowed(setup);
    UserId userId = new UserId(setup.userId());
    GammaUser user = this.userRepository.get(userId).orElseThrow();

    boolean hasTotp = this.totpRepository.isEnabled(userId);
    boolean hasPassword = this.userRepository.hasPassword(userId);
    boolean done = this.setupCompletion.isDone(setup);
    boolean needsRecoveryKey = this.setupRecoveryKey.isNeeded(setup);

    boolean canAddPasskey = !(setup.setupReason() == Reason.EMAIL && hasTotp);

    return new SignInSetupDTO(
        user.cid().value(),
        user.nick().value(),
        setup.setupReason(),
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
    Actor.Setup setup = accessGuard.requireSetup();

    if (!newPassword.equals(confirmPassword)) {
      throw new PasswordsDontMatchException();
    }

    UserId userId = new UserId(setup.userId());
    this.userRepository.lockSignInMethods(userId);
    requireStillAllowed(setup);
    SignInSetupDTO current = getSetup();
    if (current.step() == SignInState.Setup.COMPLETE) {
      throw new SetupDoneException();
    }
    if (current.step().setPassword().isEmpty()) {
      throw new RecoveryKeyFirstException();
    }
    this.userRepository.setPassword(userId, new UnencryptedPassword(newPassword));
    this.setupRecoveryKey.retireUsedKey(setup);
    this.events.publishEvent(new SignInChanged(userId, "A password was set for your account."));
    LOGGER.info("User {} set a password while setting up how they sign in", userId.value());
    return setup.setupReason();
  }

  @Transactional
  public void saveRecoveryKey(RecoveryKey key) throws RecoveryKeyNotNeededException {
    Actor.Setup setup = accessGuard.requireSetup();

    UserId userId = new UserId(setup.userId());
    this.userRepository.lockSignInMethods(userId);
    SignInSetupDTO current = getSetup();
    if (setup.setupReason() == Reason.EMAIL || current.step().saveKey().isEmpty()) {
      throw new RecoveryKeyNotNeededException();
    }

    this.recoveryKeyRepository.save(userId, key);
    LOGGER.info("User {} saved a new recovery key", userId.value());
  }

  private void requireStillAllowed(Actor.Setup setup) {
    UserId userId = new UserId(setup.userId());
    Optional<Instant> revokedAt = this.userRepository.sessionsRevokedAt(userId);
    if (this.adminRepository.isAdmin(userId)
        || this.userRepository.isLocked(userId)
        || (revokedAt.isPresent() && !setup.startedAt().isAfter(revokedAt.get()))
        || (setup.setupReason() == Reason.EMAIL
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
      boolean needsRecoveryKey) {
    SignInState.Setup step() {
      return SignInState.Setup.resume(done, needsRecoveryKey, !canAddPasskey);
    }
  }

  public static final class RecoveryKeyNotNeededException extends Exception {}

  public static final class SetupDoneException extends Exception {}

  public static final class RecoveryKeyFirstException extends Exception {}

  public static final class PasswordsDontMatchException extends Exception {}
}
