package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.SignInLimitReset;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AccountRevocations {
  private final CredentialRepository credentials;
  private final EmailChangeRepository emailChanges;
  private final MailService mail;
  private final ApplicationEventPublisher events;

  public AccountRevocations(
      CredentialRepository credentials,
      EmailChangeRepository emailChanges,
      MailService mail,
      ApplicationEventPublisher events) {
    this.credentials = credentials;
    this.emailChanges = emailChanges;
    this.mail = mail;
    this.events = events;
  }

  public void setLocked(UserId user, boolean locked) {
    credentials.setLocked(user, locked);
    if (locked) withdrawPasswordReset(user);
  }

  public SessionStart revokeSessions(UserId user) {
    var start = credentials.revokeSessions(user);
    withdrawPasswordReset(user);
    return start;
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
    withdrawPasswordReset(user);
    withdrawEmailChange(user);
  }

  private void withdrawPasswordReset(UserId user) {
    mail.cancelChallenge(new Challenge(Flow.PASSWORD_RESET, user.value().toString()));
  }

  private void withdrawEmailChange(UserId user) {
    mail.cancelChallenge(new Challenge(Flow.EMAIL_CHANGE, user.value().toString()));
  }
}
