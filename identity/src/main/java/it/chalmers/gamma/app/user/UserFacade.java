package it.chalmers.gamma.app.user;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class UserFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(UserFacade.class);

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final DataDeletionRecorder dataDeletionRecorder;
  private final EmailChangeRepository emailChangeRepository;
  private final RecentSignIn recentSignIn;
  private final ApplicationEventPublisher events;
  private final UsableAdminGuard usableAdminGuard;

  public UserFacade(
      AccessGuard accessGuard,
      UserRepository userRepository,
      DataDeletionRecorder dataDeletionRecorder,
      EmailChangeRepository emailChangeRepository,
      RecentSignIn recentSignIn,
      ApplicationEventPublisher events,
      UsableAdminGuard usableAdminGuard) {
    this.accessGuard = accessGuard;
    this.userRepository = userRepository;
    this.dataDeletionRecorder = dataDeletionRecorder;
    this.emailChangeRepository = emailChangeRepository;
    this.recentSignIn = recentSignIn;
    this.events = events;
    this.usableAdminGuard = usableAdminGuard;
  }

  @Transactional
  public void deleteUser(UUID id) {
    accessGuard.require(isAdmin());
    this.usableAdminGuard.lockAsAdmin().assertUsableAdminRemainsWithout(new UserId(id));

    try {
      this.userRepository
          .get(new UserId(id))
          .ifPresent(this.dataDeletionRecorder::recordAccountDeletion);
      this.userRepository.delete(new UserId(id));
    } catch (UserRepository.UserNotFoundException e) {
      LOGGER.debug("User {} was already removed", id);
    }
  }

  @Transactional
  public void setLocked(UUID id, boolean locked) throws CannotLockYourselfException {
    accessGuard.require(isAdmin());
    UsableAdminGuard.Check usableAdmin = this.usableAdminGuard.lockAsAdmin();

    UserId userId = new UserId(id);

    if (locked
        && accessGuard.actor() instanceof Actor.SignedIn signedIn
        && signedIn.userId().equals(userId)) {
      throw new CannotLockYourselfException();
    }

    this.userRepository.setLocked(userId, locked);
    usableAdmin.assertUsableAdminRemains();
  }

  public static class CannotLockYourselfException extends Exception {}

  public static class EmailNotUniqueException extends RuntimeException {}

  @Transactional
  public void updateUser(UpdateUser updateUser) {
    accessGuard.require(isAdmin());

    UserId userId = new UserId(updateUser.id);
    this.userRepository.lockSignInMethods(userId);
    GammaUser oldUser = this.userRepository.get(userId).orElseThrow();
    Email previousEmail = oldUser.extended().email();
    Email newEmail = new Email(updateUser.email);
    boolean emailChanged = !newEmail.value().equalsIgnoreCase(previousEmail.value());

    if (emailChanged && !this.recentSignIn.isRecent()) {
      throw new AccessGuard.AccessDeniedException();
    }
    if (emailChanged
        && this.userRepository
            .findId(newEmail)
            .filter(owner -> !owner.equals(userId))
            .isPresent()) {
      throw new EmailNotUniqueException();
    }

    this.userRepository.save(
        oldUser
            .editProfile(
                new Nick(updateUser.nick),
                new FirstName(updateUser.firstName),
                new LastName(updateUser.lastName),
                Language.valueOf(updateUser.language))
            .correctRegistration(new AcceptanceYear(updateUser.acceptanceYear), newEmail));

    if (emailChanged) {
      this.userRepository.requireEmailRecoveryVerification(userId);
      this.emailChangeRepository.delete(userId);
      LOGGER.warn(
          "Admin {} changed the email of the user {}; email recovery is off until it is verified",
          actingUserId(),
          userId.value());
      this.events.publishEvent(new EmailChangedByAdmin(userId, previousEmail));
    }
  }

  private UUID actingUserId() {
    if (accessGuard.actor() instanceof Actor.SignedIn signedIn) {
      return signedIn.userId().value();
    }
    return null;
  }

  public record UpdateUser(
      UUID id,
      String nick,
      String firstName,
      String lastName,
      String email,
      String language,
      int acceptanceYear) {}
}
