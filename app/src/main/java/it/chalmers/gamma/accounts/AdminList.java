package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.RecoveryKeys;
import it.chalmers.gamma.signin.UsableAdminGuard;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Decides who is an administrator. The whole list is replaced at once. */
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

  /** {@code loaded} is who the page showed as administrators before it was edited. */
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
    for (var user : after) {
      if (!before.contains(user)) promoteAndRevokeRecoveryKey(user);
    }
    for (var user : before) {
      if (!after.contains(user)) this.admins.set(user, false);
    }
    usableAdmin.assertUsableAdminRemains();
  }

  private void promoteAndRevokeRecoveryKey(UserId user) {
    this.admins.set(user, true);
    this.recoveryKeys.remove(user);
  }
}
