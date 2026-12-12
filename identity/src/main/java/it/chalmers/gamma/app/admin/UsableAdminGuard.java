package it.chalmers.gamma.app.admin;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.CurrentActor;
import it.chalmers.gamma.app.user.domain.UserId;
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
    Check check = lock();
    if (!(actors.current() instanceof Actor.SignedIn signedIn)
        || !this.adminRepository.isUnlockedAdmin(signedIn.userId())) {
      throw new AccessGuard.AccessDeniedException();
    }
    return check;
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

  public static final class NoUsableAdminLeftException extends RuntimeException {}
}
