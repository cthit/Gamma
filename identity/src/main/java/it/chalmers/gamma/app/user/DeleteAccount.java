package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeleteAccount {

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final ClientRepository clientRepository;
  private final RecentSignIn recentSignIn;
  private final UsableAdminGuard usableAdminGuard;
  private final DataDeletionRecorder dataDeletionRecorder;

  public DeleteAccount(
      AccessGuard accessGuard,
      UserRepository userRepository,
      ClientRepository clientRepository,
      RecentSignIn recentSignIn,
      UsableAdminGuard usableAdminGuard,
      DataDeletionRecorder dataDeletionRecorder) {
    this.accessGuard = accessGuard;
    this.userRepository = userRepository;
    this.clientRepository = clientRepository;
    this.recentSignIn = recentSignIn;
    this.usableAdminGuard = usableAdminGuard;
    this.dataDeletionRecorder = dataDeletionRecorder;
  }

  @Transactional
  public void deleteMe(String password, boolean clientDataDeleted)
      throws ConfirmationExpiredException {
    if (!(accessGuard.actor() instanceof Actor.SignedIn signedIn)) {
      return;
    }
    GammaUser me = signedIn.gammaUser();
    UsableAdminGuard.Check usableAdmin = this.usableAdminGuard.lock();
    // Recovery may finish while this request waits. Refresh and check credentials only
    // after acquiring the same lock used by recovery and credential changes.
    this.userRepository.lockSignInMethods(me.id());
    if (!this.recentSignIn.isCurrent()) {
      throw new AccessGuard.AccessDeniedException();
    }
    boolean hasPassword = this.userRepository.hasPassword(me.id());
    if (!hasPassword && !this.recentSignIn.isRecent()) {
      throw new ConfirmationExpiredException();
    }
    if (hasPassword && !CurrentPassword.matches(userRepository, me.id(), password)) {
      throw new IllegalArgumentException();
    }
    if (!clientRepository.getAllUserClients(me.id()).isEmpty() && !clientDataDeleted) {
      throw new ClientDataAcknowledgementRequiredException();
    }

    try {
      usableAdmin.assertUsableAdminRemainsWithout(me.id());
      dataDeletionRecorder.recordAccountDeletion(me);
      userRepository.delete(me.id());
    } catch (UserRepository.UserNotFoundException e) {
      throw new IllegalStateException();
    }
  }

  public static class ClientDataAcknowledgementRequiredException extends RuntimeException {}

  public static final class ConfirmationExpiredException extends Exception {}
}
