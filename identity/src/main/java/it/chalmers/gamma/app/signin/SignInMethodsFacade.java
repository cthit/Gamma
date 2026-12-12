package it.chalmers.gamma.app.signin;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.isAtSignInStep;
import static it.chalmers.gamma.app.authentication.AccessGuard.isNotSignedIn;
import static it.chalmers.gamma.app.authentication.AccessGuard.isSignedIn;

import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.signin.domain.PasskeyRepository;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.signin.domain.TotpSecret;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignInMethodsFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(SignInMethodsFacade.class);

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final AdminRepository adminRepository;
  private final PasskeyRepository passkeyRepository;
  private final TotpRepository totpRepository;
  private final RecoveryKeyRepository recoveryKeyRepository;
  private final RecentSignIn recentSignIn;
  private final ApplicationEventPublisher events;
  private final PasswordResetRepository passwordResetRepository;
  private final EmailChangeRepository emailChangeRepository;
  private final TotpCodeLimit totpCodeLimit;
  private final EmailSignInCodes emailSignInCodes;
  private final String baseUrl;
  private final UsableAdminGuard usableAdminGuard;

  public SignInMethodsFacade(
      AccessGuard accessGuard,
      UserRepository userRepository,
      AdminRepository adminRepository,
      PasskeyRepository passkeyRepository,
      TotpRepository totpRepository,
      RecoveryKeyRepository recoveryKeyRepository,
      RecentSignIn recentSignIn,
      ApplicationEventPublisher events,
      PasswordResetRepository passwordResetRepository,
      EmailChangeRepository emailChangeRepository,
      TotpCodeLimit totpCodeLimit,
      EmailSignInCodes emailSignInCodes,
      @Value("${application.base-url}") String baseUrl,
      UsableAdminGuard usableAdminGuard) {
    this.accessGuard = accessGuard;
    this.recentSignIn = recentSignIn;
    this.userRepository = userRepository;
    this.adminRepository = adminRepository;
    this.passkeyRepository = passkeyRepository;
    this.totpRepository = totpRepository;
    this.recoveryKeyRepository = recoveryKeyRepository;
    this.events = events;
    this.passwordResetRepository = passwordResetRepository;
    this.emailChangeRepository = emailChangeRepository;
    this.totpCodeLimit = totpCodeLimit;
    this.emailSignInCodes = emailSignInCodes;
    this.baseUrl = baseUrl;
    this.usableAdminGuard = usableAdminGuard;
  }

  public SignInMethodsDTO getMine() {
    this.accessGuard.require(isSignedIn());
    return get(me().id());
  }

  /**
   * The sign-in methods of the user at a sign-in step, who may not have finished signing in yet.
   * Only for deciding which step comes next and what it shows.
   */
  public SignInMethodsDTO getMineAtSignInStep() {
    this.accessGuard.require(isAtSignInStep());
    return get(meAtSignInStep().id());
  }

  public SignInMethodsDTO getForUser(UUID userId) {
    this.accessGuard.require(isAdmin());
    return get(new UserId(userId));
  }

  public TotpSecret startTotpSetup() throws TotpUnavailableException {
    this.accessGuard.require(isSignedIn());

    requireCanUseTotp(me().id());
    return TotpCodes.generateSecret();
  }

  public boolean canUseTotp() {
    this.accessGuard.require(isSignedIn());
    UserId me = me().id();
    return password(me).isPresent();
  }

  public boolean canUseRecoveryKey() {
    this.accessGuard.require(isSignedIn());
    return !userIsAdmin(me().id());
  }

  public OptionalLong checkTotpCode(TotpSecret secret, String code) {
    this.accessGuard.require(isSignedIn());
    return TotpCodes.matchingTimeStep(secret, code, Instant.now());
  }

  @Transactional
  public boolean enableTotp(TotpSecret secret, long usedTimeStep, RecoveryKey newRecoveryKey)
      throws RecoveryKeyRequiredException, TotpUnavailableException {
    this.accessGuard.require(isSignedIn());

    UserId me = me().id();
    lockAndRecheck(me);
    var current = password(me).orElseThrow(TotpUnavailableException::new);
    current
        .enableTotp(newRecoveryKey != null || recoveryKeyRepository.createdAt(me).isPresent())
        .orElseThrow(RecoveryKeyRequiredException::new);
    if (newRecoveryKey != null) this.recoveryKeyRepository.save(me, newRecoveryKey);

    boolean replacing = this.totpRepository.isEnabled(me);
    this.totpRepository.save(me, secret, usedTimeStep);
    if (replacing) {
      this.userRepository.revokeSessions(me);
    }
    changed(me, "Your authenticator app was set up or replaced.");
    LOGGER.info("User {} set up an authenticator app", me.value());
    return replacing;
  }

  public boolean totpSetupNeedsRecoveryKey() {
    this.accessGuard.require(isSignedIn());
    return this.recoveryKeyRepository.createdAt(me().id()).isEmpty();
  }

  @Transactional
  public void disableTotp() {
    this.accessGuard.require(isSignedIn());

    UserId me = me().id();
    lockAndRecheck(me);
    this.totpRepository.delete(me);
    removeRecoveryKeyIfUnneeded(me);
    this.userRepository.revokeSessions(me);
    changed(me, "Your authenticator app was removed.");
    LOGGER.info("User {} removed their authenticator app", me.value());
  }

  /**
   * Removes one of the user's passkeys. A user who isn't an admin replaces their last passkey with
   * a password instead, see {@link #replaceLastPasskeyWithPassword}. An admin may remove their last
   * passkey while another usable admin remains, and then needs another admin to recover them.
   */
  @Transactional
  public void removePasskey(String credentialId) throws LastSignInMethodException {
    this.accessGuard.require(isSignedIn());

    UserId me = me().id();
    UsableAdminGuard.Check usableAdmin = this.usableAdminGuard.lock();
    lockAndRecheck(me);
    List<Passkey> passkeys = this.passkeyRepository.getAll(me);
    if (passkeys.stream().noneMatch(passkey -> passkey.credentialId().equals(credentialId))) {
      return;
    }
    SignInState.removePasskey(
            userIsAdmin(me), passkeys.size(), () -> userRepository.hasPassword(me))
        .orElseThrow(LastSignInMethodException::new);

    if (this.passkeyRepository.delete(me, credentialId)) {
      usableAdmin.assertUsableAdminRemains();
      this.userRepository.revokeSessions(me);
      changed(me, "A passkey was removed from your account.");
      LOGGER.info("User {} removed a passkey", me.value());
    }
  }

  /**
   * Removes the last passkey of a user who isn't an admin, and sets a password to sign in with
   * instead in the same change. Returns a time after the sessions were revoked, which this browser
   * can be trusted for email codes from.
   */
  @Transactional
  public Instant replaceLastPasskeyWithPassword(String credentialId, String newPassword)
      throws NotLastPasskeyException, PasswordUnavailableException {
    this.accessGuard.require(isSignedIn());

    UserId me = me().id();
    UsableAdminGuard.Check usableAdmin = this.usableAdminGuard.lock();
    lockAndRecheck(me);
    if (userIsAdmin(me)) {
      throw new PasswordUnavailableException();
    }
    List<Passkey> passkeys = this.passkeyRepository.getAll(me);
    SignInState.enrolled(passkeys.size())
        .flatMap(keys -> keys.replaceLast(passkeys.getFirst().credentialId().equals(credentialId)))
        .orElseThrow(NotLastPasskeyException::new);

    this.userRepository.setPassword(me, new UnencryptedPassword(newPassword));
    this.passkeyRepository.delete(me, credentialId);
    usableAdmin.assertUsableAdminRemains();
    this.userRepository.revokeSessions(me);
    changed(me, "Your last passkey was removed, and you now sign in with a password.");
    LOGGER.info("User {} replaced their last passkey with a password", me.value());
    return this.userRepository.sessionsRevokedAt(me).orElseThrow().plusMillis(1);
  }

  @Transactional
  public void removePassword() throws LastSignInMethodException {
    this.accessGuard.require(isSignedIn());

    UserId me = me().id();
    lockAndRecheck(me);
    if (!this.passkeyRepository.hasAny(me)) {
      throw new LastSignInMethodException();
    }

    this.userRepository.removePassword(me);
    this.totpRepository.delete(me);
    removeRecoveryKeyIfUnneeded(me);
    this.userRepository.revokeSessions(me);
    changed(me, "Your password was removed.");
    LOGGER.info("User {} removed their password", me.value());
  }

  @Transactional
  public void replaceRecoveryKey(RecoveryKey key) throws RecoveryKeyUnavailableException {
    this.accessGuard.require(isSignedIn());

    UserId me = me().id();
    lockAndRecheck(me);
    replaceKey(me, key);
    changed(me, "Your recovery key was replaced.");
    LOGGER.info("User {} created a new recovery key", me.value());
  }

  @Transactional
  public void disableEmailRecovery(RecoveryKey newRecoveryKey)
      throws RecoveryKeyUnavailableException {
    this.accessGuard.require(isSignedIn());

    UserId me = me().id();
    lockAndRecheck(me);
    var recovery = SignInState.Recovery.disableEmail(replaceKey(me, newRecoveryKey));
    this.userRepository.setEmailRecoveryEnabled(me, recovery.emailEnabled());
    changed(me, "Email recovery was turned off and a new recovery key was saved.");
    LOGGER.info("User {} turned off email recovery", me.value());
  }

  @Transactional
  public void enableEmailRecovery() throws RecoveryEmailUnverifiedException {
    this.accessGuard.require(isSignedIn());

    UserId me = me().id();
    lockAndRecheck(me);
    boolean unverified = this.userRepository.emailRecoveryRequiresVerification(me);
    var recovery =
        SignInState.Recovery.enableEmail(
                unverified, !unverified && this.totpRepository.isEnabled(me))
            .orElseThrow(RecoveryEmailUnverifiedException::new);
    this.userRepository.setEmailRecoveryEnabled(me, true);
    if (!recovery.hasKey()) this.recoveryKeyRepository.delete(me);
    changed(me, "Email recovery was turned on.");
    LOGGER.info("User {} turned on email recovery", me.value());
  }

  @Transactional
  public String resetSignInMethods(UUID userIdValue)
      throws AdminRecoveryRequiresDemotionException, UserLockedException {
    this.accessGuard.require(isAdmin());
    UserId userId = new UserId(userIdValue);
    if (userId.equals(me().id())) {
      throw new IllegalArgumentException("Admins can't reset how they sign in themselves");
    }
    this.userRepository.lockSignInMethods(userId);
    if (!userIsAdmin(me().id()) || !this.recentSignIn.isRecent()) {
      throw new AccessGuard.AccessDeniedException();
    }
    var target = recoveryTarget(userId);
    if (target == SignInState.Account.ADMIN) throw new AdminRecoveryRequiresDemotionException();
    resetForAdminRecovery(target.recover(userId).orElseThrow(UserLockedException::new));
    PasswordResetRepository.IssuedToken reset;
    try {
      reset = this.passwordResetRepository.createAdminRecoveryToken(userId);
    } catch (PasswordResetRepository.UserNotFoundException e) {
      throw new IllegalStateException(e);
    }
    changed(
        userId,
        "An admin reset how you sign in. Your old credentials and sessions were revoked. Email recovery is off until you verify a current email address.");
    LOGGER.warn(
        "Admin {} reset how the user {} signs in and issued a recovery link",
        me().id().value(),
        userIdValue);
    return this.baseUrl + "/admin-recovery?token=" + reset.token().value();
  }

  public boolean isAdminRecoveryAllowed(String inputToken) {
    this.accessGuard.require(isNotSignedIn());
    return this.passwordResetRepository
        .getUserOfValidAdminRecoveryToken(new PasswordResetToken(inputToken))
        .filter(userId -> recoveryTarget(userId).allowsRecovery())
        .isPresent();
  }

  @Transactional
  public AdminRecoverySetup useAdminRecoveryLink(String inputToken) {
    this.accessGuard.require(isNotSignedIn());
    PasswordResetToken token = new PasswordResetToken(inputToken);
    UserId userId =
        this.passwordResetRepository
            .getUserOfValidAdminRecoveryToken(token)
            .orElseThrow(PasswordResetRepository.TokenNotFoundRuntimeException::new);
    this.userRepository.lockSignInMethods(userId);
    var transition =
        recoveryTarget(userId)
            .recover(userId)
            .orElseThrow(PasswordResetRepository.TokenNotFoundRuntimeException::new);
    this.passwordResetRepository.useAdminRecoveryToken(token);
    resetForAdminRecovery(transition);
    changed(
        userId,
        "An admin-issued recovery link was used to set up new sign-in credentials. Email recovery remains off.");
    return new AdminRecoverySetup(
        userId.value(), this.userRepository.sessionsRevokedAt(userId).orElseThrow().plusMillis(1));
  }

  private SignInState.Account recoveryTarget(UserId userId) {
    boolean admin = userIsAdmin(userId);
    return SignInState.Account.of(admin, !admin && this.userRepository.isLocked(userId));
  }

  private void resetForAdminRecovery(SignInState.AdminRecovery transition) {
    var userId = transition.user();
    this.passkeyRepository.deleteAll(userId);
    this.totpRepository.delete(userId);
    this.totpCodeLimit.reset(userId);
    this.emailSignInCodes.reset(userId);
    this.recoveryKeyRepository.delete(userId);
    this.emailChangeRepository.delete(userId);
    this.userRepository.removePassword(userId);
    this.userRepository.setEmailRecoveryEnabled(userId, false);
    this.userRepository.requireEmailRecoveryVerification(userId);
    this.userRepository.revokeSessions(userId);
  }

  public record AdminRecoverySetup(UUID userId, Instant startedAt) {}

  private SignInMethodsDTO get(UserId userId) {
    boolean admin = userIsAdmin(userId);
    boolean emailRecoverySetting = this.userRepository.isEmailRecoveryEnabled(userId);
    return new SignInMethodsDTO(
        this.userRepository.hasPassword(userId),
        this.passkeyRepository.getAll(userId),
        this.totpRepository.isEnabled(userId),
        !admin && emailRecoverySetting,
        this.userRepository.emailRecoveryRequiresVerification(userId),
        this.recoveryKeyRepository.createdAt(userId).orElse(null),
        admin);
  }

  private void removeRecoveryKeyIfUnneeded(UserId userId) {
    if (!this.totpRepository.isEnabled(userId)
        && this.userRepository.isEmailRecoveryEnabled(userId)) {
      this.recoveryKeyRepository.delete(userId);
    }
  }

  private void lockAndRecheck(UserId userId) {
    this.userRepository.lockSignInMethods(userId);
    if (!this.recentSignIn.isRecent()) {
      throw new AccessGuard.AccessDeniedException();
    }
  }

  private void changed(UserId userId, String description) {
    this.events.publishEvent(new SignInChanged(userId, description));
  }

  private boolean userIsAdmin(UserId userId) {
    return this.adminRepository.isAdmin(userId);
  }

  private SignInState.KeyReplacement replaceKey(UserId userId, RecoveryKey key)
      throws RecoveryKeyUnavailableException {
    var replacement =
        SignInState.KeyReplacement.issue(userIsAdmin(userId), key)
            .orElseThrow(RecoveryKeyUnavailableException::new);
    recoveryKeyRepository.save(userId, replacement.key());
    return replacement;
  }

  private void requireCanUseTotp(UserId userId) throws TotpUnavailableException {
    password(userId).orElseThrow(TotpUnavailableException::new);
  }

  private Optional<SignInState.Password> password(UserId id) {
    boolean admin = userIsAdmin(id);
    return SignInState.password(admin, !admin && userRepository.hasPassword(id));
  }

  private GammaUser meAtSignInStep() {
    return switch (accessGuard.actor()) {
      case Actor.SignedIn signedIn -> signedIn.gammaUser();
      case Actor.SigningIn signingIn -> signingIn.gammaUser();
      case null, default ->
          throw new IllegalCallerException("Can only be called by sessions at a sign-in step");
    };
  }

  private GammaUser me() {
    if (accessGuard.actor() instanceof Actor.SignedIn userAuthentication) {
      return userAuthentication.gammaUser();
    }
    throw new IllegalCallerException("Can only be called by signed in sessions");
  }

  public record SignInMethodsDTO(
      boolean hasPassword,
      List<Passkey> passkeys,
      boolean totpEnabled,
      boolean emailRecovery,
      boolean recoveryEmailUnverified,
      Instant recoveryKeyCreatedAt,
      boolean isAdmin) {

    public boolean hasPasskeys() {
      return !this.passkeys.isEmpty();
    }

    public boolean hasRecoveryKey() {
      return this.recoveryKeyCreatedAt != null;
    }
  }

  public static final class LastSignInMethodException extends Exception {}

  /** The passkey is gone, or the user has other passkeys and can simply remove it. */
  public static final class NotLastPasskeyException extends Exception {}

  /** Admins sign in with passkeys only. */
  public static final class PasswordUnavailableException extends Exception {}

  public static final class AdminRecoveryRequiresDemotionException extends Exception {}

  public static final class UserLockedException extends Exception {}

  public static final class RecoveryEmailUnverifiedException extends Exception {}

  public static final class RecoveryKeyRequiredException extends Exception {}

  /** An authenticator app is only used together with a password, and never by admins. */
  public static final class TotpUnavailableException extends Exception {}

  /** Admins sign in with passkeys only and have no recovery key. */
  public static final class RecoveryKeyUnavailableException extends Exception {}
}
