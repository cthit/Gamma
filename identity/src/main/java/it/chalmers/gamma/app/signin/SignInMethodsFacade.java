package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.signin.domain.PasskeyRepository;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.signin.domain.TotpSecret;
import it.chalmers.gamma.app.user.AccountRevocations;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.RecoverySettings;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignInMethodsFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(SignInMethodsFacade.class);

  private final AccessGuard accessGuard;
  private final CredentialRepository credentials;
  private final RecoverySettings recoverySettings;
  private final AdminRepository adminRepository;
  private final PasskeyRepository passkeyRepository;
  private final TotpRepository totpRepository;
  private final RecoveryKeyRepository recoveryKeyRepository;
  private final RecentSignIn recentSignIn;
  private final ApplicationEventPublisher events;
  private final AccountRevocations revocations;
  private final UsableAdminGuard usableAdminGuard;

  public SignInMethodsFacade(
      AccessGuard accessGuard,
      CredentialRepository credentials,
      RecoverySettings recoverySettings,
      AdminRepository adminRepository,
      PasskeyRepository passkeyRepository,
      TotpRepository totpRepository,
      RecoveryKeyRepository recoveryKeyRepository,
      RecentSignIn recentSignIn,
      ApplicationEventPublisher events,
      AccountRevocations revocations,
      UsableAdminGuard usableAdminGuard) {
    this.accessGuard = accessGuard;
    this.recentSignIn = recentSignIn;
    this.credentials = credentials;
    this.recoverySettings = recoverySettings;
    this.adminRepository = adminRepository;
    this.passkeyRepository = passkeyRepository;
    this.totpRepository = totpRepository;
    this.recoveryKeyRepository = recoveryKeyRepository;
    this.events = events;
    this.revocations = revocations;
    this.usableAdminGuard = usableAdminGuard;
  }

  public TotpSecret startTotpSetup() throws TotpUnavailableException {
    requireCanUseTotp(accessGuard.requireUser().userId());
    return TotpCodes.generateSecret();
  }

  public boolean canUseTotp() {
    UserId me = accessGuard.requireUser().userId();
    return canUseTotp(me);
  }

  public boolean canUseRecoveryKey() {
    return !userIsAdmin(accessGuard.requireUser().userId());
  }

  public OptionalLong checkTotpCode(TotpSecret secret, String code) {
    accessGuard.requireUser();
    return TotpCodes.matchingTimeStep(secret, code, Instant.now());
  }

  @Transactional
  public boolean enableTotp(TotpSecret secret, long usedTimeStep, RecoveryKey newRecoveryKey)
      throws RecoveryKeyRequiredException, TotpUnavailableException {
    UserId me = accessGuard.requireUser().userId();
    lockAndRecheck(me);
    requireCanUseTotp(me);
    if (newRecoveryKey == null && recoveryKeyRepository.createdAt(me).isEmpty()) {
      throw new RecoveryKeyRequiredException();
    }
    if (newRecoveryKey != null) this.recoveryKeyRepository.save(me, newRecoveryKey);

    boolean replacing = this.totpRepository.isEnabled(me);
    this.totpRepository.save(me, secret, usedTimeStep);
    if (replacing) {
      revocations.revokeSessions(me);
    }
    changed(me, "Your authenticator app was set up or replaced.");
    LOGGER.info("User {} set up an authenticator app", me.value());
    return replacing;
  }

  public boolean totpSetupNeedsRecoveryKey() {
    return this.recoveryKeyRepository.createdAt(accessGuard.requireUser().userId()).isEmpty();
  }

  @Transactional
  public void disableTotp() {
    UserId me = accessGuard.requireUser().userId();
    lockAndRecheck(me);
    this.totpRepository.delete(me);
    removeRecoveryKeyIfUnneeded(me);
    revocations.revokeSessions(me);
    changed(me, "Your authenticator app was removed.");
    LOGGER.info("User {} removed their authenticator app", me.value());
  }

  @Transactional
  public void removePasskey(String credentialId) throws LastSignInMethodException {
    UserId me = accessGuard.requireUser().userId();
    UsableAdminGuard.Check usableAdmin = this.usableAdminGuard.lock();
    lockAndRecheck(me);
    List<Passkey> passkeys = this.passkeyRepository.getAll(me);
    if (passkeys.stream().noneMatch(passkey -> passkey.credentialId().equals(credentialId))) {
      return;
    }
    if (!SignInState.canRemovePasskey(
        userIsAdmin(me), passkeys.size(), () -> credentials.hasPassword(me))) {
      throw new LastSignInMethodException();
    }

    if (this.passkeyRepository.delete(me, credentialId)) {
      usableAdmin.assertUsableAdminRemains();
      revocations.revokeSessions(me);
      changed(me, "A passkey was removed from your account.");
      LOGGER.info("User {} removed a passkey", me.value());
    }
  }

  @Transactional
  public SessionStart replaceLastPasskeyWithPassword(String credentialId, String newPassword)
      throws NotLastPasskeyException, PasswordUnavailableException {
    UserId me = accessGuard.requireUser().userId();
    UsableAdminGuard.Check usableAdmin = this.usableAdminGuard.lock();
    lockAndRecheck(me);
    if (userIsAdmin(me)) {
      throw new PasswordUnavailableException();
    }
    List<Passkey> passkeys = this.passkeyRepository.getAll(me);
    if (!SignInState.isLastPasskey(passkeys, credentialId)) throw new NotLastPasskeyException();

    this.credentials.setPassword(me, new UnencryptedPassword(newPassword));
    this.passkeyRepository.delete(me, credentialId);
    usableAdmin.assertUsableAdminRemains();
    var start = revocations.revokeSessions(me);
    changed(me, "Your last passkey was removed, and you now sign in with a password.");
    LOGGER.info("User {} replaced their last passkey with a password", me.value());
    return start;
  }

  @Transactional
  public void removePassword() throws LastSignInMethodException {
    UserId me = accessGuard.requireUser().userId();
    lockAndRecheck(me);
    if (!this.passkeyRepository.hasAny(me)) {
      throw new LastSignInMethodException();
    }

    this.credentials.removePassword(me);
    this.totpRepository.delete(me);
    removeRecoveryKeyIfUnneeded(me);
    revocations.revokeSessions(me);
    changed(me, "Your password was removed.");
    LOGGER.info("User {} removed their password", me.value());
  }

  @Transactional
  public void replaceRecoveryKey(RecoveryKey key) throws RecoveryKeyUnavailableException {
    UserId me = accessGuard.requireUser().userId();
    lockAndRecheck(me);
    replaceKey(me, key);
    changed(me, "Your recovery key was replaced.");
    LOGGER.info("User {} created a new recovery key", me.value());
  }

  @Transactional
  public void disableEmailRecovery(RecoveryKey newRecoveryKey)
      throws RecoveryKeyUnavailableException {
    UserId me = accessGuard.requireUser().userId();
    lockAndRecheck(me);
    replaceKey(me, newRecoveryKey);
    this.recoverySettings.setEmailRecoveryEnabled(me, false);
    this.revocations.withdrawPasswordReset(me);
    changed(me, "Email recovery was turned off and a new recovery key was saved.");
    LOGGER.info("User {} turned off email recovery", me.value());
  }

  @Transactional
  public void enableEmailRecovery() throws RecoveryEmailUnverifiedException {
    UserId me = accessGuard.requireUser().userId();
    lockAndRecheck(me);
    if (this.recoverySettings.emailRecoveryRequiresVerification(me)) {
      throw new RecoveryEmailUnverifiedException();
    }
    this.recoverySettings.setEmailRecoveryEnabled(me, true);
    if (!this.totpRepository.isEnabled(me)) this.recoveryKeyRepository.delete(me);
    changed(me, "Email recovery was turned on.");
    LOGGER.info("User {} turned on email recovery", me.value());
  }

  private void removeRecoveryKeyIfUnneeded(UserId userId) {
    if (!SignInState.needsRecoveryKey(
        totpRepository.isEnabled(userId), recoverySettings.isEmailRecoveryEnabled(userId))) {
      this.recoveryKeyRepository.delete(userId);
    }
  }

  private void lockAndRecheck(UserId userId) {
    this.credentials.lockSignInMethods(userId);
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

  private void replaceKey(UserId userId, RecoveryKey key) throws RecoveryKeyUnavailableException {
    if (userIsAdmin(userId)) throw new RecoveryKeyUnavailableException();
    recoveryKeyRepository.save(userId, Objects.requireNonNull(key));
  }

  private void requireCanUseTotp(UserId userId) throws TotpUnavailableException {
    if (!canUseTotp(userId)) throw new TotpUnavailableException();
  }

  private boolean canUseTotp(UserId id) {
    return !userIsAdmin(id) && credentials.hasPassword(id);
  }

  public static final class LastSignInMethodException extends Exception {}

  public static final class NotLastPasskeyException extends Exception {}

  public static final class PasswordUnavailableException extends Exception {}

  public static final class RecoveryEmailUnverifiedException extends Exception {}

  public static final class RecoveryKeyRequiredException extends Exception {}

  public static final class TotpUnavailableException extends Exception {}

  public static final class RecoveryKeyUnavailableException extends Exception {}
}
