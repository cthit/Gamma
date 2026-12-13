package it.chalmers.gamma.app.user.passwordreset;

import static it.chalmers.gamma.app.authentication.AccessGuard.isNotSignedIn;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.signin.SignInChanged;
import it.chalmers.gamma.app.signin.domain.PasskeyRepository;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.user.AccountRevocations;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.RecoverySettings;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserResetPasswordFacade {

  private final AccessGuard accessGuard;
  private final CredentialRepository credentials;
  private final RecoverySettings recoverySettings;
  private final PasswordResetRepository passwordResetRepository;
  private final AdminRepository adminRepository;
  private final TotpRepository totpRepository;
  private final PasskeyRepository passkeyRepository;
  private final ApplicationEventPublisher events;
  private final AccountRevocations revocations;

  public UserResetPasswordFacade(
      AccessGuard accessGuard,
      CredentialRepository credentials,
      RecoverySettings recoverySettings,
      PasswordResetRepository passwordResetRepository,
      AdminRepository adminRepository,
      TotpRepository totpRepository,
      PasskeyRepository passkeyRepository,
      ApplicationEventPublisher events,
      AccountRevocations revocations) {
    this.accessGuard = accessGuard;
    this.revocations = revocations;
    this.adminRepository = adminRepository;
    this.totpRepository = totpRepository;
    this.passkeyRepository = passkeyRepository;
    this.events = events;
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

    UnencryptedPassword unencryptedPassword = new UnencryptedPassword(newPassword);

    PasswordResetToken token = new PasswordResetToken(inputToken);
    UserId userId = lockRecoverableOwner(token);
    this.passwordResetRepository.useToken(token);

    this.credentials.setPassword(userId, unencryptedPassword);
    this.passkeyRepository.deleteAll(userId);
    var start = revocations.resetSignIn(userId);
    this.events.publishEvent(
        new SignInChanged(
            userId,
            "Your password was reset through email. Old passkeys and sessions were revoked. An existing authenticator app is still required."));
    return start;
  }

  public Optional<ResetOptions> getResetOptions(String token) {
    this.accessGuard.require(isNotSignedIn());

    return this.passwordResetRepository
        .getUserOfValidToken(new PasswordResetToken(token))
        .filter(this::canRecoverByEmail)
        .map(userId -> new ResetOptions(emailStep(userId).canRegisterPasskey()));
  }

  @Transactional
  public SessionStart useTokenToSetUpPasskey(String inputToken) {
    this.accessGuard.require(isNotSignedIn());

    PasswordResetToken token = new PasswordResetToken(inputToken);
    UserId owner = lockRecoverableOwner(token);
    if (!emailStep(owner).canRegisterPasskey()) {
      throw new IllegalArgumentException("Can only reset the password");
    }

    this.passwordResetRepository.useToken(token);
    this.passkeyRepository.deleteAll(owner);
    this.credentials.removePassword(owner);
    var start = revocations.resetSignIn(owner);
    this.events.publishEvent(
        new SignInChanged(
            owner,
            "Email recovery was used to set up a new sign-in method. Your old credentials and sessions were revoked."));
    return start;
  }

  private SignInState.Setup emailStep(UserId owner) {
    return SignInState.Setup.resume(false, false, this.totpRepository.isEnabled(owner));
  }

  private boolean canRecoverByEmail(UserId userId) {
    try {
      return !this.adminRepository.isAdmin(userId)
          && this.recoverySettings.isEmailRecoveryEnabled(userId);
    } catch (UserRepository.UserNotFoundException e) {
      return false;
    }
  }

  private UserId lockRecoverableOwner(PasswordResetToken token) {
    UserId owner =
        this.passwordResetRepository
            .getUserOfValidToken(token)
            .orElseThrow(PasswordResetRepository.TokenNotFoundRuntimeException::new);
    this.credentials.lockSignInMethods(owner);
    if (!canRecoverByEmail(owner)) {
      throw new PasswordResetRepository.TokenNotFoundRuntimeException();
    }
    return owner;
  }

  public record ResetOptions(boolean canSetUpPasskey) {}
}
