package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.platform.Refusal;
import org.springframework.stereotype.Service;

@Service
public class UsableAdminGuard {

  private final Admins admins;

  UsableAdminGuard(Admins admins) {
    this.admins = admins;
  }

  public Check lockForOwnChange() {
    this.admins.lockAdminChanges();
    return new Check(this.admins.countUsable() > 0);
  }

  public Check lockForAdminChange() {
    lockAndVerifyAdmin();
    return new Check(this.admins.countUsable() > 0);
  }

  public UserId lockAndVerifyAdmin() {
    if (!Caller.isAdmin()) throw Refusal.denied();
    this.admins.lockAdminChanges();
    var me = Caller.me();
    if (!this.admins.lockIfActiveAdmin(me)) throw Refusal.denied();
    return me;
  }

  public final class Check {

    private final boolean hadUsableAdmin;

    private Check(boolean hadUsableAdmin) {
      this.hadUsableAdmin = hadUsableAdmin;
    }

    public void assertUsableAdminRemains() {
      if (this.hadUsableAdmin && UsableAdminGuard.this.admins.countUsable() == 0) throw noneLeft();
    }

    public void assertUsableAdminRemainsWithout(UserId user) {
      if (this.hadUsableAdmin && UsableAdminGuard.this.admins.countUsableExcept(user) == 0) {
        throw noneLeft();
      }
    }
  }

  private static Refusal noneLeft() {
    return Refusal.notPossible(
        "No admin would be able to sign in after this change, so it was not saved. At least one"
            + " admin who is not locked must have a passkey.");
  }
}
