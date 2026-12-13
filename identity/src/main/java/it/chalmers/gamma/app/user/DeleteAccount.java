package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.ClientOwnership;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeleteAccount {

  private final AccessGuard accessGuard;
  private final CredentialRepository credentials;
  private final ClientOwnership clients;
  private final RecentSignIn recentSignIn;
  private final UsableAdminGuard usableAdminGuard;
  private final AccountRemoval removal;

  public DeleteAccount(
      AccessGuard accessGuard,
      CredentialRepository credentials,
      ClientOwnership clients,
      RecentSignIn recentSignIn,
      UsableAdminGuard usableAdminGuard,
      AccountRemoval removal) {
    this.accessGuard = accessGuard;
    this.credentials = credentials;
    this.clients = clients;
    this.recentSignIn = recentSignIn;
    this.usableAdminGuard = usableAdminGuard;
    this.removal = removal;
  }

  @Transactional
  public void deleteMe(String password, boolean clientDataDeleted)
      throws ConfirmationExpiredException {
    if (!(accessGuard.actor() instanceof Actor.SignedIn signedIn)) {
      return;
    }
    GammaUser me = signedIn.gammaUser();
    UsableAdminGuard.Check usableAdmin = this.usableAdminGuard.lock();
    this.credentials.lockSignInMethods(me.id());
    if (!this.recentSignIn.isCurrent()) {
      throw new AccessGuard.AccessDeniedException();
    }
    boolean hasPassword = this.credentials.hasPassword(me.id());
    if (!hasPassword && !this.recentSignIn.isRecent()) {
      throw new ConfirmationExpiredException();
    }
    if (hasPassword && !CurrentPassword.matches(credentials, me.id(), password)) {
      throw new IllegalArgumentException();
    }
    if (clients.ownsAny(me.id()) && !clientDataDeleted) {
      throw new ClientDataAcknowledgementRequiredException();
    }

    usableAdmin.assertUsableAdminRemainsWithout(me.id());
    removal.remove(me);
  }

  public static class ClientDataAcknowledgementRequiredException extends RuntimeException {}

  public static final class ConfirmationExpiredException extends Exception {}
}
