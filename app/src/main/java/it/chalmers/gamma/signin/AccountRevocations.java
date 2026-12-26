package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.Mail;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ends what lets someone in to an account: its sessions, what clients may do for it, and the links
 * and codes that are mailed.
 *
 * <p>Mail that is not delivered yet is withdrawn together with what it is about.
 */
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

  /** Locking an account ends its sessions as well. */
  public void setLocked(UserId user, boolean locked) {
    this.credentials.setLocked(user, locked);
    if (locked) revokeGrantsAndResetMail(user);
  }

  /** Mailed links to reset the password stop working too. */
  public SessionStart revokeSessions(UserId user) {
    var start = this.credentials.revokeSessions(user);
    revokeGrantsAndResetMail(user);
    return start;
  }

  /** As {@link #revokeSessions}, and forgets the wrong attempts to sign in. */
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

  /** Only what is not delivered yet. The links in it are left to whoever calls. */
  public void withdrawMail(UserId user) {
    withdraw(Flow.PASSWORD_RESET, user);
    withdraw(Flow.EMAIL_CHANGE, user);
  }

  private void withdraw(Flow flow, UserId user) {
    this.mail.withdraw(new Challenge(flow, user.value().toString()));
  }
}
