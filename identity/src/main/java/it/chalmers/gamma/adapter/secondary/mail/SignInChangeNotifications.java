package it.chalmers.gamma.adapter.secondary.mail;

import it.chalmers.gamma.adapter.secondary.jdbc.user.AccountQueries;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.SignInChanged;
import it.chalmers.gamma.app.signin.TotpCodesGuessed;
import it.chalmers.gamma.app.user.EmailChangedByAdmin;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class SignInChangeNotifications {

  private final AccountQueries users;
  private final MailService mail;

  public SignInChangeNotifications(AccountQueries users, MailService mail) {
    this.users = users;
    this.mail = mail;
  }

  @EventListener
  public void changed(SignInChanged change) {
    this.users
        .findById(change.userId().value())
        .ifPresent(user ->
            this.mail.sendSecurityNotification(
                user.email(),
                "Your sign-in security at the IT division of Chalmers changed",
                "The sign-in security of account "
                    + user.cid()
                    + " changed.\n\n"
                    + change.description()
                    + "\n\nIf you did not do this, contact ita@chalmers.it immediately."));
  }

  @EventListener
  public void totpCodesGuessed(TotpCodesGuessed guessed) {
    this.users
        .findById(guessed.userId().value())
        .ifPresent(user ->
            this.mail.sendSecurityNotification(
                user.email(),
                "Someone may know your password at the IT division of Chalmers",
                """
                Too many wrong authenticator app codes were entered after signing in to the account %s with its password.

                If that wasn't you, someone knows your password. Codes from your authenticator app are not accepted for up to a day. Sign in with your recovery key to set up a new password, or, if email recovery is on, reset your password with "Forgot password" on the sign-in page.

                If you need help, contact ita@chalmers.it.
                """
                    .formatted(user.cid())));
  }

  @EventListener
  public void emailChangedByAdmin(EmailChangedByAdmin change) {
    String previous = change.previousEmail().value();
    String owner = change.userId().value().toString();
    this.mail.cancelChallenge(new Challenge(Flow.PASSWORD_RESET, owner));
    this.mail.cancelChallenge(new Challenge(Flow.EMAIL_CHANGE, owner));
    this.users
        .findById(change.userId().value())
        .ifPresent(user -> {
          String message =
              """
              An admin changed the email address of the account %s at the IT division of Chalmers.

              Email recovery is off until the new address is verified through Change email in the profile.

              If you did not ask for this, contact ita@chalmers.it immediately.
              """
                  .formatted(user.cid());
          notifyEmailChange(previous, message);
          if (!user.email().equalsIgnoreCase(previous)) {
            notifyEmailChange(user.email(), message);
          }
        });
  }

  private void notifyEmailChange(String to, String message) {
    this.mail.sendSecurityNotification(
        to, "The email of your account at the IT division of Chalmers was changed", message);
  }
}
