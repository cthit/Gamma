package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.SignInChanged;
import it.chalmers.gamma.app.signin.TotpCodeLimit;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserPasswords {

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final RecentSignIn recentSignIn;
  private final ApplicationEventPublisher events;
  private final TotpCodeLimit totpCodeLimit;
  private final EmailSignInCodes emailSignInCodes;

  public UserPasswords(
      AccessGuard accessGuard,
      UserRepository userRepository,
      RecentSignIn recentSignIn,
      ApplicationEventPublisher events,
      TotpCodeLimit totpCodeLimit,
      EmailSignInCodes emailSignInCodes) {
    this.accessGuard = accessGuard;
    this.userRepository = userRepository;
    this.recentSignIn = recentSignIn;
    this.events = events;
    this.totpCodeLimit = totpCodeLimit;
    this.emailSignInCodes = emailSignInCodes;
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

    UserId id = signedIn.gammaUser().id();
    userRepository.lockSignInMethods(id);
    if (!recentSignIn.isRecent()) {
      throw new AccessGuard.AccessDeniedException();
    }
    if (SignInState.Password.confirmed(
            userRepository.hasPassword(id),
            () -> CurrentPassword.matches(userRepository, id, updatePassword.oldPassword))
        .isEmpty()) {
      throw new PasswordIncorrectException();
    }

    userRepository.setPassword(id, new UnencryptedPassword(updatePassword.newPassword));
    userRepository.revokeSessions(id);
    totpCodeLimit.reset(id);
    emailSignInCodes.reset(id);
    events.publishEvent(
        new SignInChanged(
            id, "Your password was changed and your previous sessions were revoked."));
  }

  public boolean hasPassword() {
    return this.userRepository.hasPassword(accessGuard.requireUser().gammaUser().id());
  }

  public record UpdatePassword(String oldPassword, String newPassword, String confirmNewPassword) {}

  public static final class NewPasswordNotConfirmedException extends Exception {}

  public static final class PasswordIncorrectException extends Exception {}
}
