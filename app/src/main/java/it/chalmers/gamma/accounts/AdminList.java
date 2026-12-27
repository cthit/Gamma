package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.RecoveryKeys;
import it.chalmers.gamma.signin.UsableAdminGuard;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AdminList {
  private final Admins admins;
  private final UsableAdminGuard usableAdmins;
  private final RecentSignIn recentSignIn;
  private final RecoveryKeys recoveryKeys;

  AdminList(
      Admins admins,
      UsableAdminGuard usableAdmins,
      RecentSignIn recentSignIn,
      RecoveryKeys recoveryKeys) {
    this.admins = admins;
    this.usableAdmins = usableAdmins;
    this.recentSignIn = recentSignIn;
    this.recoveryKeys = recoveryKeys;
  }

  Set<UserId> get() {
    return Set.copyOf(this.admins.all());
  }

  @Transactional
  public void replace(Set<UserId> loaded, Set<UserId> after) {
    var usableAdmin = this.usableAdmins.lockForAdminChange();
    if (!this.recentSignIn.isRecent()) throw Refusal.denied();
    if (after.isEmpty()) throw Refusal.notPossible("There must be at least one admin.");
    var before = get();
    if (!before.equals(loaded)) {
      throw Refusal.changed(
          "Someone else changed who is an admin since this page was loaded, so nothing was saved."
              + " Reload the page to see who is an admin now, then make your changes again.");
    }
    var promoted = new HashSet<>(after);
    promoted.removeAll(before);
    var demoted = new HashSet<>(before);
    demoted.removeAll(after);
    this.admins.change(promoted, demoted);
    this.recoveryKeys.removeAll(promoted);
    usableAdmin.assertUsableAdminRemains();
  }
}
