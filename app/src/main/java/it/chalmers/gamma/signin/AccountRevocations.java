package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.people.Credentials;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AccountRevocations {

  private final Credentials credentials;
  private final EmailChanges emailChanges;
  private final PasswordResets passwordResets;
  private final GrantRevocation grants;
  private final Mail mail;
  private final SignInLimits limits;

  AccountRevocations(
      Credentials credentials,
      EmailChanges emailChanges,
      PasswordResets passwordResets,
      GrantRevocation grants,
      Mail mail,
      SignInLimits limits) {
    this.credentials = credentials;
    this.emailChanges = emailChanges;
    this.passwordResets = passwordResets;
    this.grants = grants;
    this.mail = mail;
    this.limits = limits;
  }

  public void setLocked(UserId user, boolean locked) {
    this.credentials.setLocked(user, locked);
    if (locked) revokeGrantsAndResetMail(user);
  }

  public SessionStart revokeSessions(UserId user) {
    var start = this.credentials.revokeSessions(user);
    revokeGrantsAndResetMail(user);
    return start;
  }

  public SessionStart resetSignIn(UserId user) {
    var start = revokeSessions(user);
    this.limits.resetAfterCommit(user);
    return start;
  }

  private void revokeGrantsAndResetMail(UserId user) {
    this.grants.revokeAll(user);
    withdraw(Flow.PASSWORD_RESET, user);
  }

  public void withdrawPasswordReset(UserId user) {
    this.passwordResets.withdraw(user);
    withdraw(Flow.PASSWORD_RESET, user);
  }

  public void withdrawEmailChange(UserId user) {
    this.emailChanges.delete(user);
    withdraw(Flow.EMAIL_CHANGE, user);
  }

  public void withdrawMail(UserId user) {
    withdraw(Flow.PASSWORD_RESET, user);
    withdraw(Flow.EMAIL_CHANGE, user);
  }

  private void withdraw(Flow flow, UserId user) {
    this.mail.withdraw(new Challenge(flow, user.value().toString()));
  }
}
