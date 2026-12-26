package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.MailPurpose.Challenge;
import it.chalmers.gamma.mail.MailPurpose.Flow;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.Email;
import org.springframework.stereotype.Component;

/**
 * Tells people by mail when something changed about how they sign in, in case it wasn't them.
 *
 * <p>The mail is queued in the transaction that makes the change, so it is sent if and only if the
 * change is saved.
 */
@Component
public class SignInNotices {
  private final People people;
  private final MailService mail;

  SignInNotices(People people, MailService mail) {
    this.people = people;
    this.mail = mail;
  }

  /** {@code whatChanged} is shown to the owner as it is. */
  public void changed(UserId user, String whatChanged) {
    this.people
        .find(user)
        .ifPresent(person ->
            this.mail.sendSecurityNotification(
                person.email().value(),
                "Your sign-in security at the IT division of Chalmers changed",
                "The sign-in security of account "
                    + person.cid().value()
                    + " changed.\n\n"
                    + whatChanged
                    + "\n\nIf you did not do this, contact ita@chalmers.it immediately."));
  }

  void totpCodesGuessed(UserId user) {
    this.people
        .find(user)
        .ifPresent(person ->
            this.mail.sendSecurityNotification(
                person.email().value(),
                "Someone may know your password at the IT division of Chalmers",
                """
                Too many wrong authenticator app codes were entered after signing in to the account %s with its password.

                If that wasn't you, someone knows your password. Codes from your authenticator app are not accepted for up to a day. Sign in with your recovery key to set up a new password, or, if email recovery is on, reset your password with "Forgot password" on the sign-in page.

                If you need help, contact ita@chalmers.it.
                """
                    .formatted(person.cid().value())));
  }

  /** Both the old and the new address are told. */
  public void emailChangedByAdmin(UserId user, Email previous) {
    this.mail.cancelChallenge(new Challenge(Flow.PASSWORD_RESET, user.value().toString()));
    this.people
        .find(user)
        .ifPresent(person -> {
          String message =
              """
              An admin changed the email address of the account %s at the IT division of Chalmers.

              Email recovery is off until the new address is verified through Change email in the profile.

              If you did not ask for this, contact ita@chalmers.it immediately.
              """
                  .formatted(person.cid().value());
          notifyEmailChange(previous, message);
          if (!person.email().sameAddress(previous)) notifyEmailChange(person.email(), message);
        });
  }

  private void notifyEmailChange(Email to, String message) {
    this.mail.sendSecurityNotification(
        to.value(),
        "The email of your account at the IT division of Chalmers was changed",
        message);
  }
}
