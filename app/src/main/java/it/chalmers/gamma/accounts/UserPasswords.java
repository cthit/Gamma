package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.Actor;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.CredentialRepository;
import it.chalmers.gamma.signin.CurrentPassword;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.SignInChanged;
import it.chalmers.gamma.signin.UnencryptedPassword;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserPasswords {

  private final AccessGuard accessGuard;
  private final CredentialRepository credentials;
  private final RecentSignIn recentSignIn;
  private final ApplicationEventPublisher events;
  private final AccountRevocations revocations;

  public UserPasswords(
      AccessGuard accessGuard,
      CredentialRepository credentials,
      RecentSignIn recentSignIn,
      ApplicationEventPublisher events,
      AccountRevocations revocations) {
    this.accessGuard = accessGuard;
    this.credentials = credentials;
    this.recentSignIn = recentSignIn;
    this.events = events;
    this.revocations = revocations;
  }

  @Transactional
  public void updatePassword(UpdatePassword updatePassword)
      throws NewPasswordNotConfirmedException, PasswordIncorrectException {
    if (!(accessGuard.actor() instanceof Actor.SignedIn signedIn)) {
      return;
    }
    if (!updatePassword.newPassword.equals(updatePassword.confirmNewPassword)) {
      throw new NewPasswordNotConfirmedException();
    }

    UserId id = signedIn.userId();
    credentials.lockSignInMethods(id);
    if (!recentSignIn.isRecent()) {
      throw new AccessGuard.AccessDeniedException();
    }
    if (!credentials.hasPassword(id)
        || !CurrentPassword.matches(credentials, id, updatePassword.oldPassword)) {
      throw new PasswordIncorrectException();
    }

    credentials.setPassword(id, new UnencryptedPassword(updatePassword.newPassword));
    revocations.resetSignIn(id);
    events.publishEvent(
        new SignInChanged(
            id, "Your password was changed and your previous sessions were revoked."));
  }

  public boolean hasPassword() {
    return this.credentials.hasPassword(accessGuard.requireUser().userId());
  }

  public record UpdatePassword(String oldPassword, String newPassword, String confirmNewPassword) {}

  public static final class NewPasswordNotConfirmedException extends Exception {}

  public static final class PasswordIncorrectException extends Exception {}
}
