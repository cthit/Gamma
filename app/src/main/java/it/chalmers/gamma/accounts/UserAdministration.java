package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.UserExtended;
import it.chalmers.gamma.people.UserRepository;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.StaleDomainObjectException;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.EmailChangedByAdmin;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.RecoverySettings;
import it.chalmers.gamma.signin.UnencryptedPassword;
import it.chalmers.gamma.signin.UsableAdminGuard;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class UserAdministration {

  private static final Logger LOGGER = LoggerFactory.getLogger(UserAdministration.class);

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final RecoverySettings recoverySettings;
  private final AccountRemoval removal;
  private final AccountRevocations revocations;
  private final RecentSignIn recentSignIn;
  private final ApplicationEventPublisher events;
  private final UsableAdminGuard usableAdminGuard;

  public UserAdministration(
      AccessGuard accessGuard,
      UserRepository userRepository,
      RecoverySettings recoverySettings,
      AccountRemoval removal,
      AccountRevocations revocations,
      RecentSignIn recentSignIn,
      ApplicationEventPublisher events,
      UsableAdminGuard usableAdminGuard) {
    this.accessGuard = accessGuard;
    this.userRepository = userRepository;
    this.recoverySettings = recoverySettings;
    this.removal = removal;
    this.revocations = revocations;
    this.recentSignIn = recentSignIn;
    this.events = events;
    this.usableAdminGuard = usableAdminGuard;
  }

  @Transactional
  public UUID createUser(NewUser newUser) {
    usableAdminGuard.lockAdminActor();
    requireCurrentSession();

    UserId userId = UserId.generate();
    Email email = new Email(newUser.email);
    if (this.userRepository.findId(email).isPresent()) {
      throw new EmailNotUniqueException();
    }

    try {
      this.userRepository.create(
          new GammaUser(
              userId,
              new Cid(newUser.cid),
              new Nick(newUser.nick),
              new FirstName(newUser.firstName),
              new LastName(newUser.lastName),
              new AcceptanceYear(newUser.acceptanceYear),
              Language.valueOf(newUser.language),
              new UserExtended(email, 0, false, null)),
          new UnencryptedPassword(newUser.password));

      return userId.value();
    } catch (UserRepository.CidAlreadyInUseException e) {
      throw new CidNotUniqueException();
    } catch (UserRepository.EmailAlreadyInUseException e) {
      throw new EmailNotUniqueException();
    }
  }

  public record NewUser(
      String password,
      String nick,
      String firstName,
      String lastName,
      String email,
      int acceptanceYear,
      String cid,
      String language) {}

  public static final class CidNotUniqueException extends RuntimeException {}

  private void requireCurrentSession() {
    if (!recentSignIn.isCurrent()) throw new AccessGuard.AccessDeniedException();
  }

  private UsableAdminGuard.Check lockForAccountChange() {
    var check = usableAdminGuard.lockAsAdmin();
    requireCurrentSession();
    return check;
  }

  @Transactional
  public void deleteUser(UUID id) {
    var user = new UserId(id);
    lockForAccountChange().assertUsableAdminRemainsWithout(user);
    removal.remove(user);
  }

  @Transactional
  public void setLocked(UUID id, boolean locked) throws CannotLockYourselfException {
    UsableAdminGuard.Check usableAdmin = lockForAccountChange();

    UserId userId = new UserId(id);

    if (locked && accessGuard.requireUser().userId().equals(userId)) {
      throw new CannotLockYourselfException();
    }

    revocations.setLocked(userId, locked);
    usableAdmin.assertUsableAdminRemains();
  }

  public static class CannotLockYourselfException extends Exception {}

  public static final class EmailNotUniqueException extends RuntimeException {}

  @Transactional
  public void updateUser(UpdateUser updateUser) {
    var actor = usableAdminGuard.lockAdminActor();
    UserId userId = new UserId(updateUser.id);
    GammaUser oldUser =
        userRepository.lockForChange(userId).orElseThrow(UserRepository.UserNotFoundException::new);
    if (updateUser.loaded.filter(shown -> !shown.equals(Details.of(oldUser))).isPresent()) {
      throw new StaleDomainObjectException();
    }
    Email previousEmail = oldUser.extended().email();
    Email newEmail = new Email(updateUser.email);
    boolean emailChanged = !newEmail.sameAddress(previousEmail);

    if (emailChanged) {
      if (!recentSignIn.isRecent()) throw new AccessGuard.AccessDeniedException();
    } else {
      requireCurrentSession();
    }
    if (emailChanged
        && this.userRepository
            .findId(newEmail)
            .filter(owner -> !owner.equals(userId))
            .isPresent()) {
      throw new EmailNotUniqueException();
    }

    try {
      this.userRepository.save(
          oldUser
              .editProfile(
                  new Nick(updateUser.nick),
                  new FirstName(updateUser.firstName),
                  new LastName(updateUser.lastName),
                  Language.valueOf(updateUser.language))
              .correctRegistration(new AcceptanceYear(updateUser.acceptanceYear), newEmail));
    } catch (UserRepository.EmailAlreadyInUseException conflict) {
      throw new EmailNotUniqueException();
    }

    if (emailChanged) {
      this.recoverySettings.requireEmailRecoveryVerification(userId);
      revocations.invalidateEmail(userId);
      LOGGER.warn(
          "Admin {} changed the email of the user {}; email recovery is off until it is verified",
          actor.value(),
          userId.value());
      this.events.publishEvent(new EmailChangedByAdmin(userId, previousEmail));
    } else if (!newEmail.equals(previousEmail)) {
      revocations.withdrawLinks(userId);
    }
  }

  public record UpdateUser(
      UUID id,
      String nick,
      String firstName,
      String lastName,
      String email,
      String language,
      int acceptanceYear,
      Optional<Details> loaded) {}

  public record Details(
      String nick,
      String firstName,
      String lastName,
      String email,
      String language,
      int acceptanceYear) {
    static Details of(GammaUser user) {
      return new Details(
          user.nick().value(),
          user.firstName().value(),
          user.lastName().value(),
          user.extended().email().value(),
          user.language().name(),
          user.acceptanceYear().value());
    }
  }
}
