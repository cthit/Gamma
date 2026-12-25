package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.signin.SignInState.Recovery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class RecoveryCredentials {
  private final CredentialRepository passwords;
  private final PasskeyRepository passkeys;
  private final TotpRepository totp;
  private final RecoveryKeyRepository keys;
  private final RecoverySettings settings;
  private final AccountRevocations revocations;

  RecoveryCredentials(
      CredentialRepository passwords,
      PasskeyRepository passkeys,
      TotpRepository totp,
      RecoveryKeyRepository keys,
      RecoverySettings settings,
      AccountRevocations revocations) {
    this.passwords = passwords;
    this.passkeys = passkeys;
    this.totp = totp;
    this.keys = keys;
    this.settings = settings;
    this.revocations = revocations;
  }

  public SessionStart resetByAdmin(Recovery recovery) {
    var user = recovery.user();
    keys.delete(user);
    revocations.cancelEmailChange(user);
    settings.setEmailRecoveryEnabled(user, false);
    settings.requireEmailRecoveryVerification(user);
    return clearSignInMethods(recovery);
  }

  public SessionStart clearSignInMethods(Recovery recovery) {
    var user = recovery.user();
    passkeys.deleteAll(user);
    totp.delete(user);
    passwords.removePassword(user);
    return revocations.resetSignIn(user);
  }
}
