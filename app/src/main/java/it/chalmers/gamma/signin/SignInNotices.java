package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.Email;
import org.springframework.stereotype.Component;

@Component
public class SignInNotices {
  private final People people;
  private final Mail mail;

  SignInNotices(People people, Mail mail) {
    this.people = people;
    this.mail = mail;
  }

  public void changed(UserId user, String whatChanged) {
    this.people
        .find(user)
        .ifPresent(person ->
            this.mail.sendNotice(
                person.email(),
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
            this.mail.sendNotice(
                person.email(),
                "Someone may know your password at the IT division of Chalmers",
                """
                Too many wrong authenticator app codes were entered after signing in to the account %s with its password.

                If that wasn't you, someone knows your password. Codes from your authenticator app are not accepted for up to a day. Sign in with your recovery key to set up a new password, or, if email recovery is on, reset your password with "Forgot password" on the sign-in page.

                If you need help, contact ita@chalmers.it.
                """
                    .formatted(person.cid().value())));
  }

  public void emailChangedByAdmin(UserId user, Email previous) {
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
    this.mail.sendNotice(
        to, "The email of your account at the IT division of Chalmers was changed", message);
  }
}
