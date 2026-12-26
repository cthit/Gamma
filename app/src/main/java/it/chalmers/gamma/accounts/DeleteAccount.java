package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.deletion.DataHolders;
import it.chalmers.gamma.people.Credentials;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.PageRedirects;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.UsableAdminGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DeleteAccount {
  private final DataHolders dataHolders;
  private final Credentials credentials;
  private final RecentSignIn recentSignIn;
  private final UsableAdminGuard admins;
  private final AccountRemoval removal;

  DeleteAccount(
      DataHolders dataHolders,
      Credentials credentials,
      RecentSignIn recentSignIn,
      UsableAdminGuard admins,
      AccountRemoval removal) {
    this.dataHolders = dataHolders;
    this.credentials = credentials;
    this.recentSignIn = recentSignIn;
    this.admins = admins;
    this.removal = removal;
  }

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
    if (!clientDataDeleted && this.dataHolders.ownsAnyClient(me)) {
      throw Refusal.field(
          "clientDataDeleted",
          "Confirm that you have deleted the personal data collected through your clients.");
    }
    usableAdmin.assertUsableAdminRemainsWithout(me);
    this.removal.remove(me);
  }
}
