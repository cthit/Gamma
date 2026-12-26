package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.Mail;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AccountRevocations {
  private final Credentials credentials;
  private final EmailChangeRepository emailChanges;
  private final PasswordResetRepository resets;
  private final GrantRevocation grants;
  private final Mail mail;
  private final ApplicationEventPublisher events;

  public AccountRevocations(
      Credentials credentials,
      EmailChangeRepository emailChanges,
      PasswordResetRepository resets,
      GrantRevocation grants,
      Mail mail,
      ApplicationEventPublisher events) {
    this.credentials = credentials;
    this.emailChanges = emailChanges;
    this.resets = resets;
    this.grants = grants;
    this.mail = mail;
    this.events = events;
  }

  public void setLocked(UserId user, boolean locked) {
    credentials.setLocked(user, locked);
    if (locked) revokeAccess(user);
  }

  public SessionStart revokeSessions(UserId user) {
    var start = credentials.revokeSessions(user);
    revokeAccess(user);
    return start;
  }

  private void revokeAccess(UserId user) {
    grants.revokeAll(user);
    cancelResetMail(user);
  }

  public void withdrawPasswordReset(UserId user) {
    resets.withdraw(user);
    cancelResetMail(user);
  }

  public SessionStart resetSignIn(UserId user) {
    var start = revokeSessions(user);
    events.publishEvent(new SignInLimitReset.Requested(user));
    return start;
  }

  public void invalidateEmail(UserId user) {
    emailChanges.delete(user);
    withdrawLinks(user);
  }

  public void cancelEmailChange(UserId user) {
    emailChanges.delete(user);
    withdrawEmailChange(user);
  }

  public void withdrawLinks(UserId user) {
    cancelResetMail(user);
    withdrawEmailChange(user);
  }

  private void cancelResetMail(UserId user) {
    mail.withdraw(new Challenge(Flow.PASSWORD_RESET, user.value().toString()));
  }

  private void withdrawEmailChange(UserId user) {
    mail.withdraw(new Challenge(Flow.EMAIL_CHANGE, user.value().toString()));
  }
}
