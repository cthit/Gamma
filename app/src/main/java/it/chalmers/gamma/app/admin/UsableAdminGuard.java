package it.chalmers.gamma.app.admin;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.CurrentActor;
import it.chalmers.gamma.app.user.domain.UserId;
import org.springframework.stereotype.Service;

/**
 * Keeps at least one admin able to sign in: an admin who isn't locked and has a passkey. Admins
 * can't use email or admin recovery, so without one nobody could administer Gamma again.
 */
@Service
public class UsableAdminGuard {

  private final AdminRepository adminRepository;

  private final CurrentActor actors;

  public UsableAdminGuard(AdminRepository adminRepository, CurrentActor actors) {
    this.actors = actors;
    this.adminRepository = adminRepository;
  }

  /**
   * Call inside the transaction of the change, before it locks any user, then check the returned
   * {@link Check}. Changes guarded this way run one at a time.
   */
  public Check lock() {
    this.adminRepository.lockAdminChanges();
    return new Check(this.adminRepository.countUsableAdmins() > 0);
  }

  /**
   * {@link #lock()} for a change that only admins make. The request checked that its user is an
   * admin before it waited for the lock, so a user who was demoted or locked meanwhile is refused.
   */
  public Check lockAsAdmin() {
    Check check = lock();
    if (!(actors.current() instanceof Actor.SignedIn signedIn)
        || !this.adminRepository.isUnlockedAdmin(signedIn.gammaUser().id())) {
      throw new AccessGuard.AccessDeniedException();
    }
    return check;
  }

  public final class Check {

    // A fresh install starts with an admin who hasn't added a passkey yet.
    private final boolean hadUsableAdmin;

    private Check(boolean hadUsableAdmin) {
      this.hadUsableAdmin = hadUsableAdmin;
    }

    public void assertUsableAdminRemains() {
      if (this.hadUsableAdmin && adminRepository.countUsableAdmins() == 0) {
        throw new NoUsableAdminLeftException();
      }
    }

    /**
     * Checks before deleting the user, because deleting also revokes sessions and authorizations
     * that a rollback can't restore.
     */
    public void assertUsableAdminRemainsWithout(UserId userId) {
      if (this.hadUsableAdmin && adminRepository.countUsableAdminsOtherThan(userId) == 0) {
        throw new NoUsableAdminLeftException();
      }
    }
  }

  /** Unchecked, so that the transaction of the refused change is rolled back. */
  public static final class NoUsableAdminLeftException extends RuntimeException {}
}
