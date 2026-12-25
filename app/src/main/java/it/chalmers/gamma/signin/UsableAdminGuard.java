package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.Actor;
import it.chalmers.gamma.access.CurrentActor;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AdminRepository;
import it.chalmers.gamma.platform.Refusal;
import org.springframework.stereotype.Service;

@Service
public class UsableAdminGuard {

  private final AdminRepository adminRepository;

  private final CurrentActor actors;

  public UsableAdminGuard(AdminRepository adminRepository, CurrentActor actors) {
    this.actors = actors;
    this.adminRepository = adminRepository;
  }

  public Check lock() {
    this.adminRepository.lockAdminChanges();
    return new Check(this.adminRepository.countUsableAdmins() > 0);
  }

  public Check lockAsAdmin() {
    lockAdminActor();
    return new Check(adminRepository.countUsableAdmins() > 0);
  }

  public UserId lockAdminActor() {
    if (!(actors.current() instanceof Actor.SignedIn actor) || !actor.isAdmin()) {
      throw new AccessGuard.AccessDeniedException();
    }
    adminRepository.lockAdminChanges();
    if (!adminRepository.lockActiveAdmin(actor.userId())) {
      throw new AccessGuard.AccessDeniedException();
    }
    return actor.userId();
  }

  public final class Check {

    private final boolean hadUsableAdmin;

    private Check(boolean hadUsableAdmin) {
      this.hadUsableAdmin = hadUsableAdmin;
    }

    public void assertUsableAdminRemains() {
      if (this.hadUsableAdmin && adminRepository.countUsableAdmins() == 0) {
        throw new NoUsableAdminLeftException();
      }
    }

    public void assertUsableAdminRemainsWithout(UserId userId) {
      if (this.hadUsableAdmin && adminRepository.countUsableAdminsOtherThan(userId) == 0) {
        throw new NoUsableAdminLeftException();
      }
    }
  }

  public static final class NoUsableAdminLeftException extends Refusal {
    public NoUsableAdminLeftException() {
      super(
          Kind.NOT_POSSIBLE,
          "No admin would be able to sign in after this change, so it was not saved. At least one"
              + " admin who is not locked must have a passkey.");
    }
  }
}
