package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.PageRedirects;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.UsableAdminGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** People delete their own account, with their password or a recent sign-in. */
@Service
class DeleteAccount {
  private final Db db;
  private final Credentials credentials;
  private final RecentSignIn recentSignIn;
  private final UsableAdminGuard admins;
  private final AccountRemoval removal;

  DeleteAccount(
      Db db,
      Credentials credentials,
      RecentSignIn recentSignIn,
      UsableAdminGuard admins,
      AccountRemoval removal) {
    this.db = db;
    this.credentials = credentials;
    this.recentSignIn = recentSignIn;
    this.admins = admins;
    this.removal = removal;
  }

  /**
   * Those who own a client must say that they have deleted what it collected about others, since
   * nobody can ask them afterwards.
   */
  @Transactional
  public void deleteMe(String password, boolean clientDataDeleted) {
    var me = Caller.me();
    var usableAdmin = this.admins.lockForOwnChange();
    this.credentials.lock(me);
    if (!this.recentSignIn.isCurrent()) throw Refusal.denied();
    if (this.credentials.hasPassword(me)) {
      if (!this.credentials.isPassword(me, password)) {
        throw Refusal.field("password", "Incorrect password");
      }
    } else if (!this.recentSignIn.isRecent()) {
      throw PageRedirects.confirmSignIn();
    }
    if (!clientDataDeleted && this.db.exists("SELECT 1 FROM g_client WHERE created_by=?", me)) {
      throw Refusal.field(
          "clientDataDeleted",
          "Confirm that you have deleted the personal data collected through your clients.");
    }
    usableAdmin.assertUsableAdminRemainsWithout(me);
    this.removal.remove(me);
  }
}
