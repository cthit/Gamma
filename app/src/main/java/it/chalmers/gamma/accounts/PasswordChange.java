package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.SignInNotices;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Replaces a password by someone who knows it, and ends every session. */
@Service
public class PasswordChange {
  private final Credentials credentials;
  private final RecentSignIn recentSignIn;
  private final AccountRevocations revocations;
  private final SignInNotices notices;

  PasswordChange(
      Credentials credentials,
      RecentSignIn recentSignIn,
      AccountRevocations revocations,
      SignInNotices notices) {
    this.credentials = credentials;
    this.recentSignIn = recentSignIn;
    this.revocations = revocations;
    this.notices = notices;
  }

  @Transactional
  public void change(String current, NewPassword replacement) {
    var me = Caller.me();
    this.credentials.lock(me);
    if (!this.recentSignIn.isRecent()) throw Refusal.denied();
    if (!this.credentials.isPassword(me, current)) {
      throw Refusal.field("currentPassword", "Passwords not correct");
    }
    this.credentials.setPassword(me, replacement);
    this.revocations.resetSignIn(me);
    this.notices.changed(me, "Your password was changed and your previous sessions were revoked.");
  }
}
