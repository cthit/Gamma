package it.chalmers.gamma.registration;

import static it.chalmers.gamma.access.AccessGuard.isNotSignedIn;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.Passkeys;
import it.chalmers.gamma.signin.PasswordResetRepository;
import it.chalmers.gamma.signin.PasswordResetToken;
import it.chalmers.gamma.signin.SignInNotices;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserResetPasswordFacade {

  private final AccessGuard accessGuard;
  private final Credentials credentials;
  private final Credentials recoverySettings;
  private final PasswordResetRepository passwordResetRepository;
  private final Admins adminRepository;
  private final Passkeys passkeyRepository;
  private final SignInNotices notices;
  private final AccountRevocations revocations;

  public UserResetPasswordFacade(
      AccessGuard accessGuard,
      Credentials credentials,
      Credentials recoverySettings,
      PasswordResetRepository passwordResetRepository,
      Admins adminRepository,
      Passkeys passkeyRepository,
      SignInNotices notices,
      AccountRevocations revocations) {
    this.accessGuard = accessGuard;
    this.revocations = revocations;
    this.adminRepository = adminRepository;
    this.passkeyRepository = passkeyRepository;
    this.notices = notices;
    this.credentials = credentials;
    this.recoverySettings = recoverySettings;
    this.passwordResetRepository = passwordResetRepository;
  }

  @Transactional
  public SessionStart finishResetPasswordProcess(
      String inputToken, String newPassword, String confirmPassword) {
    this.accessGuard.require(isNotSignedIn());

    if (!newPassword.equals(confirmPassword)) {
      throw new IllegalArgumentException("Please properly confirm password");
    }

    NewPassword unencryptedPassword = new NewPassword(newPassword);

    PasswordResetToken token = new PasswordResetToken(inputToken);
    UserId userId = lockRecoverableOwner(token);
    this.passwordResetRepository.useToken(token);

    this.credentials.setPassword(userId, unencryptedPassword);
    this.passkeyRepository.removeAll(userId);
    var start = revocations.resetSignIn(userId);
    this.notices.changed(
        userId,
        "Your password was reset through email. Old passkeys and sessions were revoked. An existing authenticator app is still required.");
    return start;
  }

  public Optional<ResetOptions> getResetOptions(String token) {
    this.accessGuard.require(isNotSignedIn());

    return this.passwordResetRepository
        .getUserOfValidToken(new PasswordResetToken(token))
        .filter(this::canRecoverByEmail)
        .map(userId -> new ResetOptions(!hasTotp(userId)));
  }

  @Transactional
  public SessionStart useTokenToSetUpPasskey(String inputToken) {
    this.accessGuard.require(isNotSignedIn());

    PasswordResetToken token = new PasswordResetToken(inputToken);
    UserId owner = lockRecoverableOwner(token);
    if (hasTotp(owner)) {
      throw new IllegalArgumentException("Can only reset the password");
    }

    this.passwordResetRepository.useToken(token);
    this.passkeyRepository.removeAll(owner);
    this.credentials.removePassword(owner);
    var start = revocations.resetSignIn(owner);
    this.notices.changed(
        owner,
        "Email recovery was used to set up a new sign-in method. Your old credentials and sessions were revoked.");
    return start;
  }

  private boolean hasTotp(UserId owner) {
    return this.credentials.methods(owner).orElseThrow().hasTotp();
  }

  private boolean canRecoverByEmail(UserId userId) {
    return !this.adminRepository.isAdmin(userId)
        && this.recoverySettings.isEmailRecoveryEnabled(userId);
  }

  private UserId lockRecoverableOwner(PasswordResetToken token) {
    UserId owner =
        this.passwordResetRepository
            .getUserOfValidToken(token)
            .orElseThrow(PasswordResetRepository.TokenNotFoundRuntimeException::new);
    this.credentials.lock(owner);
    if (!canRecoverByEmail(owner)) {
      throw new PasswordResetRepository.TokenNotFoundRuntimeException();
    }
    return owner;
  }

  public record ResetOptions(boolean canSetUpPasskey) {}
}
