package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.platform.Refusal;
import org.springframework.stereotype.Service;

@Service
public class UsableAdminGuard {

  private final Admins adminRepository;

  public UsableAdminGuard(Admins adminRepository) {
    this.adminRepository = adminRepository;
  }

  public Check lock() {
    this.adminRepository.lockChanges();
    return new Check(this.adminRepository.countUsable() > 0);
  }

  public Check lockAsAdmin() {
    lockAdminActor();
    return new Check(adminRepository.countUsable() > 0);
  }

  public UserId lockAdminActor() {
    if (!(Caller.current() instanceof Caller.Member actor) || !actor.isAdmin()) {
      throw new AccessGuard.AccessDeniedException();
    }
    adminRepository.lockChanges();
    if (!adminRepository.lockActive(actor.userId())) {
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
      if (this.hadUsableAdmin && adminRepository.countUsable() == 0) {
        throw new NoUsableAdminLeftException();
      }
    }

    public void assertUsableAdminRemainsWithout(UserId userId) {
      if (this.hadUsableAdmin && adminRepository.countUsableExcept(userId) == 0) {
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
