package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.AuthenticatorApps;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.Passkeys;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.RecoveryKey;
import it.chalmers.gamma.signin.RecoveryKeys;
import it.chalmers.gamma.signin.SignInMethods;
import it.chalmers.gamma.signin.SignInNotices;
import it.chalmers.gamma.signin.TotpSecret;
import it.chalmers.gamma.signin.UsableAdminGuard;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Changing how you sign in yourself.
 *
 * <p>There is always a way left to sign in, and one to get back in without it: by email, or with a
 * recovery key. An administrator only has passkeys, and gets back in with the help of another one.
 *
 * <p>Taking something away ends all sessions, in case someone else had it.
 */
@Service
class MySignIn {

  private static final Logger LOGGER = LoggerFactory.getLogger(MySignIn.class);

  private final Credentials credentials;
  private final Passkeys passkeys;
  private final AuthenticatorApps apps;
  private final RecoveryKeys recoveryKeys;
  private final RecentSignIn recentSignIn;
  private final UsableAdminGuard usableAdmins;
  private final AccountRevocations revocations;
  private final SignInNotices notices;

  MySignIn(
      Credentials credentials,
      Passkeys passkeys,
      AuthenticatorApps apps,
      RecoveryKeys recoveryKeys,
      RecentSignIn recentSignIn,
      UsableAdminGuard usableAdmins,
      AccountRevocations revocations,
      SignInNotices notices) {
    this.credentials = credentials;
    this.passkeys = passkeys;
    this.apps = apps;
    this.recoveryKeys = recoveryKeys;
    this.recentSignIn = recentSignIn;
    this.usableAdmins = usableAdmins;
    this.revocations = revocations;
    this.notices = notices;
  }

  /** The app is a second factor for the password. A passkey needs none. */
  boolean mayUseTotp() {
    return mayUseTotp(mine());
  }

  private static boolean mayUseTotp(SignInMethods methods) {
    return !methods.admin() && methods.hasPassword();
  }

  boolean mayUseRecoveryKey() {
    return !Caller.isAdmin();
  }

  boolean hasRecoveryKey() {
    return this.recoveryKeys.exists(Caller.me());
  }

  enum AppSetup {
    ENABLED,
    /** There was one before. Now everyone is signed out. */
    REPLACED,
    NEEDS_RECOVERY_KEY,
    NOT_ALLOWED
  }

  /** {@code newKey} is null if they keep the recovery key they have. */
  @Transactional
  public AppSetup enableTotp(TotpSecret secret, long usedTimeStep, @Nullable RecoveryKey newKey) {
    var methods = lockMine();
    var me = methods.user();
    if (!mayUseTotp(methods)) return AppSetup.NOT_ALLOWED;
    if (newKey != null) this.recoveryKeys.save(me, newKey);
    else if (!this.recoveryKeys.exists(me)) return AppSetup.NEEDS_RECOVERY_KEY;
    this.apps.save(me, secret, usedTimeStep);
    if (methods.hasTotp()) this.revocations.revokeSessions(me);
    changed(me, "Your authenticator app was set up or replaced.");
    LOGGER.info("User {} set up an authenticator app", me.value());
    return methods.hasTotp() ? AppSetup.REPLACED : AppSetup.ENABLED;
  }

  @Transactional
  public void disableTotp() {
    var methods = lockMine();
    var me = methods.user();
    this.apps.remove(me);
    if (methods.emailRecovery()) this.recoveryKeys.remove(me);
    this.revocations.revokeSessions(me);
    changed(me, "Your authenticator app was removed.");
    LOGGER.info("User {} removed their authenticator app", me.value());
  }

  /** False if there would be no way left to sign in. */
  @Transactional
  public boolean removePasskey(String credentialId) {
    var usableAdmin = this.usableAdmins.lockForOwnChange();
    var methods = lockMine();
    var me = methods.user();
    var all = this.passkeys.of(me);
    if (all.stream().noneMatch(passkey -> passkey.credentialId().equals(credentialId))) return true;
    if (all.size() == 1 && !methods.admin() && !methods.hasPassword()) return false;
    this.passkeys.remove(me, credentialId);
    usableAdmin.assertUsableAdminRemains();
    this.revocations.revokeSessions(me);
    changed(me, "A passkey was removed from your account.");
    LOGGER.info("User {} removed a passkey", me.value());
    return true;
  }

  /** Empty if this is not their only passkey, or if they may not have a password. */
  @Transactional
  public Optional<SessionStart> replaceLastPasskey(String credentialId, NewPassword password) {
    var usableAdmin = this.usableAdmins.lockForOwnChange();
    var methods = lockMine();
    var me = methods.user();
    var all = this.passkeys.of(me);
    boolean isLast = all.size() == 1 && all.getFirst().credentialId().equals(credentialId);
    if (methods.admin() || !isLast) return Optional.empty();
    this.credentials.setPassword(me, password);
    this.passkeys.remove(me, credentialId);
    usableAdmin.assertUsableAdminRemains();
    var start = this.revocations.revokeSessions(me);
    changed(me, "Your last passkey was removed, and you now sign in with a password.");
    LOGGER.info("User {} replaced their last passkey with a password", me.value());
    return Optional.of(start);
  }

  /** False if there would be no way left to sign in. */
  @Transactional
  public boolean removePassword() {
    var methods = lockMine();
    var me = methods.user();
    if (!methods.hasPasskey()) return false;
    this.credentials.removePassword(me);
    this.apps.remove(me);
    if (methods.emailRecovery()) this.recoveryKeys.remove(me);
    this.revocations.revokeSessions(me);
    changed(me, "Your password was removed.");
    LOGGER.info("User {} removed their password", me.value());
    return true;
  }

  /** False if they may not have one. */
  @Transactional
  public boolean replaceRecoveryKey(RecoveryKey key) {
    var methods = lockMine();
    var me = methods.user();
    if (methods.admin()) return false;
    this.recoveryKeys.save(me, key);
    changed(me, "Your recovery key was replaced.");
    LOGGER.info("User {} created a new recovery key", me.value());
    return true;
  }

  /** False if they may not have a recovery key, which they need instead. */
  @Transactional
  public boolean disableEmailRecovery(RecoveryKey newKey) {
    var methods = lockMine();
    var me = methods.user();
    if (methods.admin()) return false;
    this.recoveryKeys.save(me, newKey);
    this.credentials.setEmailRecoveryEnabled(me, false);
    this.revocations.withdrawPasswordReset(me);
    changed(me, "Email recovery was turned off and a new recovery key was saved.");
    LOGGER.info("User {} turned off email recovery", me.value());
    return true;
  }

  /**
   * False if an administrator has changed the address, and they have not shown that it is theirs.
   */
  @Transactional
  public boolean enableEmailRecovery() {
    var methods = lockMine();
    var me = methods.user();
    if (this.credentials.emailRecoveryRequiresVerification(me)) return false;
    this.credentials.setEmailRecoveryEnabled(me, true);
    if (!methods.hasTotp()) this.recoveryKeys.remove(me);
    changed(me, "Email recovery was turned on.");
    LOGGER.info("User {} turned on email recovery", me.value());
    return true;
  }

  /** Two changes can't mix after this. While they waited for it, their session may have ended. */
  private SignInMethods lockMine() {
    this.credentials.lock(Caller.me());
    if (!this.recentSignIn.isRecent()) throw Refusal.denied();
    return mine();
  }

  private SignInMethods mine() {
    return this.credentials.methods(Caller.me()).orElseThrow(Person::notFound);
  }

  private void changed(UserId me, String whatChanged) {
    this.notices.changed(me, whatChanged);
  }
}
