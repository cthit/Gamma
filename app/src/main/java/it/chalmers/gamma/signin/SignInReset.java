package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Credentials;
import it.chalmers.gamma.people.NewPassword;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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

  public SessionStart replacePasswordAndPasskeys(UserId user, NewPassword password) {
    this.credentials.setPassword(user, password);
    this.passkeys.removeAll(user);
    return this.revocations.resetSignIn(user);
  }

  public SessionStart byOwner(UserId user) {
    this.passkeys.removeAll(user);
    this.apps.remove(user);
    this.credentials.removePassword(user);
    return this.revocations.resetSignIn(user);
  }

  public SessionStart byAdmin(UserId user) {
    this.recoveryKeys.remove(user);
    this.revocations.withdrawEmailChange(user);
    this.credentials.setEmailRecoveryEnabled(user, false);
    this.credentials.requireEmailRecoveryVerification(user);
    return byOwner(user);
  }
}
