package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.platform.Refusal;
import org.springframework.stereotype.Service;

/**
 * Makes sure that at least one administrator can sign in: one with a passkey who is not locked.
 *
 * <p>Lock first, then make the change, then assert. Two administrators who remove each other at the
 * same time then take turns.
 */
@Service
public class UsableAdminGuard {

  private final Admins admins;

  UsableAdminGuard(Admins admins) {
    this.admins = admins;
  }

  /** For changes people make to their own account. */
  public Check lockForOwnChange() {
    this.admins.lockAdminChanges();
    return new Check(this.admins.countUsable() > 0);
  }

  /** For changes that only administrators make. */
  public Check lockForAdminChange() {
    lockAndVerifyAdmin();
    return new Check(this.admins.countUsable() > 0);
  }

  /** The caller, who is still an administrator now that nobody else can change that. */
  public UserId lockAndVerifyAdmin() {
    if (!Caller.isAdmin()) throw Refusal.denied();
    this.admins.lockAdminChanges();
    var me = Caller.me();
    if (!this.admins.lockIfActiveAdmin(me)) throw Refusal.denied();
    return me;
  }

  /** If nobody could sign in before the change either, it does not make things worse. */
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
