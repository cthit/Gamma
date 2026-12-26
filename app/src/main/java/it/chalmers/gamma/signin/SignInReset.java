package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes away every way to sign in to an account, for someone who has lost theirs.
 *
 * <p>Only a setup that starts with the answer gets in after that. The caller holds the lock of the
 * account and has checked that it {@link SignInMethods#allowsRecovery() may be recovered}.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class SignInReset {

  private final Credentials credentials;
  private final Passkeys passkeys;
  private final AuthenticatorApps apps;
  private final RecoveryKeys recoveryKeys;
  private final AccountRevocations revocations;

  SignInReset(
      Credentials credentials,
      Passkeys passkeys,
      AuthenticatorApps apps,
      RecoveryKeys recoveryKeys,
      AccountRevocations revocations) {
    this.credentials = credentials;
    this.passkeys = passkeys;
    this.apps = apps;
    this.recoveryKeys = recoveryKeys;
    this.revocations = revocations;
  }

  /** The recovery key stays until the setup is done, so that a failed one can start over. */
  public SessionStart byOwner(UserId user) {
    this.passkeys.removeAll(user);
    this.apps.remove(user);
    this.credentials.removePassword(user);
    return this.revocations.resetSignIn(user);
  }

  /** Nothing the account had before is trusted, not even its email address. */
  public SessionStart byAdmin(UserId user) {
    this.recoveryKeys.remove(user);
    this.revocations.withdrawEmailChange(user);
    this.credentials.setEmailRecoveryEnabled(user, false);
    this.credentials.requireEmailRecoveryVerification(user);
    return byOwner(user);
  }
}
