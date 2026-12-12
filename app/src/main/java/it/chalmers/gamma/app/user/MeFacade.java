package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientOwnerOfficial;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.ClientUserOwner;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequest;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.image.domain.Image;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.SignInChanged;
import it.chalmers.gamma.app.signin.TotpCodeLimit;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.user.domain.*;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class MeFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(MeFacade.class);

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final ClientRepository clientRepository;
  private final GroupRepository groupRepository;
  private final ImageService imageService;
  private final RecentSignIn recentSignIn;
  private final ApplicationEventPublisher events;
  private final AuthorizationRevocations authorizations;
  private final DataDeletionRecorder dataDeletionRecorder;
  private final DataDeletionRequestRepository dataDeletionRequestRepository;
  private final UsableAdminGuard usableAdminGuard;
  private final TotpCodeLimit totpCodeLimit;
  private final EmailSignInCodes emailSignInCodes;

  public MeFacade(
      AccessGuard accessGuard,
      UserRepository userRepository,
      ClientRepository clientRepository,
      GroupRepository groupRepository,
      ImageService imageService,
      RecentSignIn recentSignIn,
      ApplicationEventPublisher events,
      AuthorizationRevocations authorizations,
      DataDeletionRecorder dataDeletionRecorder,
      DataDeletionRequestRepository dataDeletionRequestRepository,
      UsableAdminGuard usableAdminGuard,
      TotpCodeLimit totpCodeLimit,
      EmailSignInCodes emailSignInCodes) {
    this.accessGuard = accessGuard;
    this.totpCodeLimit = totpCodeLimit;
    this.emailSignInCodes = emailSignInCodes;
    this.recentSignIn = recentSignIn;
    this.events = events;
    this.userRepository = userRepository;
    this.clientRepository = clientRepository;
    this.groupRepository = groupRepository;
    this.imageService = imageService;
    this.authorizations = authorizations;
    this.dataDeletionRecorder = dataDeletionRecorder;
    this.dataDeletionRequestRepository = dataDeletionRequestRepository;
    this.usableAdminGuard = usableAdminGuard;
  }

  public List<UserApprovedClientDTO> getSignedInUserApprovals() {
    UserId id = accessGuard.requireUser().gammaUser().id();
    return this.clientRepository.getClientsByUserApproved(id).stream()
        .map(UserApprovedClientDTO::new)
        .toList();
  }

  @Transactional
  public void deleteUserApproval(UUID clientUid) {
    GammaUser me = accessGuard.requireUser().gammaUser();
    ClientUid uid = new ClientUid(clientUid);
    this.dataDeletionRecorder.recordApprovalRevoked(me, uid);
    if (this.clientRepository.isApprovedByUser(me.id(), uid)) {
      this.clientRepository
          .get(uid)
          .filter(client -> client.owner() instanceof ClientUserOwner)
          .ifPresent(client ->
              this.clientRepository.rememberWithdrawnContact(me.id(), client.clientUid()));
    }
    this.clientRepository.deleteUserApproval(uid, me.id());
    this.authorizations.revokeForUser(me.id().value().toString(), clientUid.toString());
  }

  public List<UserApprovedClientDTO> getWithdrawnContacts() {
    UserId id = accessGuard.requireUser().gammaUser().id();
    return this.clientRepository.getWithdrawnContacts(id).stream()
        .map(UserApprovedClientDTO::new)
        .toList();
  }

  public void dismissWithdrawnContact(UUID clientUid) {
    this.clientRepository.dismissWithdrawnContact(
        accessGuard.requireUser().gammaUser().id(), new ClientUid(clientUid));
  }

  public AccountDeletionOverviewDTO getAccountDeletionOverview() {
    GammaUser me = accessGuard.requireUser().gammaUser();
    List<String> officialClients = new ArrayList<>();
    Map<UserId, OwnerContact> owners = new LinkedHashMap<>();

    for (Client client :
        Stream.concat(
                this.clientRepository.getClientsByUserApproved(me.id()).stream(),
                this.clientRepository.getWithdrawnContacts(me.id()).stream())
            .distinct()
            .toList()) {
      if (client.owner() instanceof ClientOwnerOfficial) {
        officialClients.add(client.prettyName().value());
      } else if (client.owner() instanceof ClientUserOwner(UserId ownerId)) {
        OwnerContact contact = owners.get(ownerId);
        if (contact == null) {
          Optional<Email> email = this.clientRepository.getUserOwnerEmail(client.clientUid());
          if (email.isEmpty()) {
            continue;
          }
          contact =
              new OwnerContact(
                  this.userRepository.get(ownerId).orElse(null), email.get(), new ArrayList<>());
          owners.put(ownerId, contact);
        }
        contact.clients().add(client.prettyName().value());
      }
    }

    List<UnofficialClientOwnerDTO> ownerDTOs =
        owners.values().stream()
            .map(contact ->
                new UnofficialClientOwnerDTO(
                    contact.owner() == null
                        ? contact.email().value()
                        : "%s '%s' %s"
                            .formatted(
                                contact.owner().firstName().value(),
                                contact.owner().nick().value(),
                                contact.owner().lastName().value()),
                    contact.owner() == null ? null : contact.owner().firstName().value(),
                    contact.email().value(),
                    contact.clients().stream().sorted(String::compareToIgnoreCase).toList()))
            .sorted(
                Comparator.comparing(UnofficialClientOwnerDTO::name, String::compareToIgnoreCase))
            .toList();

    return new AccountDeletionOverviewDTO(
        me.id().value(),
        me.cid().value(),
        me.firstName().value(),
        Stream.concat(
                officialClients.stream(),
                this.dataDeletionRequestRepository.getOpenFor(me.id()).stream()
                    .map(DataDeletionRequest::clientName)
                    .map(PrettyName::value))
            .distinct()
            .sorted(String::compareToIgnoreCase)
            .toList(),
        this.dataDeletionRequestRepository.hasClearedFor(me.id()),
        ownerDTOs,
        this.clientRepository.getAllUserClients(me.id()).stream()
            .map(client -> client.prettyName().value())
            .sorted(String::compareToIgnoreCase)
            .toList());
  }

  public MeDTO getMe() {
    if (!(accessGuard.actor() instanceof Actor.SignedIn signedIn)) {
      throw new IllegalCallerException("Can only be called by signed in sessions");
    }
    GammaUser user = signedIn.gammaUser();
    boolean isAdmin = signedIn.isAdmin();

    List<MyMembership> groups =
        this.groupRepository.getAllByUser(user.id()).stream().map(MyMembership::new).toList();

    return new MeDTO(
        user, groups, isAdmin, this.userRepository.emailRecoveryRequiresVerification(user.id()));
  }

  public void updateMe(UpdateMe updateMe) {
    if (accessGuard.actor() instanceof Actor.SignedIn userAuthentication) {
      GammaUser oldMe = userAuthentication.gammaUser();
      GammaUser newMe =
          new GammaUser(
              oldMe.id(),
              oldMe.cid(),
              new Nick(updateMe.nick),
              new FirstName(updateMe.firstName),
              new LastName(updateMe.lastName),
              oldMe.acceptanceYear(),
              Language.valueOf(updateMe.language),
              oldMe.extended());

      this.userRepository.save(newMe);
    }
  }

  @Transactional
  public void updatePassword(UpdatePassword updatePassword)
      throws NewPasswordNotConfirmedException, PasswordIncorrectException {
    if (accessGuard.actor() instanceof Actor.SignedIn userAuthentication) {
      if (!updatePassword.newPassword.equals(updatePassword.confirmNewPassword)) {
        throw new NewPasswordNotConfirmedException();
      }

      GammaUser me = userAuthentication.gammaUser();
      this.userRepository.lockSignInMethods(me.id());
      if (!this.recentSignIn.isRecent()) {
        throw new AccessGuard.AccessDeniedException();
      }
      // A current password that isn't even a valid password is just as wrong as any other.
      if (this.userRepository.hasPassword(me.id())
          && isCurrentPassword(me, updatePassword.oldPassword)) {
        this.userRepository.setPassword(
            me.id(), new UnencryptedPassword(updatePassword.newPassword));
        this.userRepository.revokeSessions(me.id());
        this.totpCodeLimit.reset(me.id());
        this.emailSignInCodes.reset(me.id());
        this.events.publishEvent(
            new SignInChanged(
                me.id(), "Your password was changed and your previous sessions were revoked."));
      } else {
        throw new PasswordIncorrectException();
      }
    }
  }

  @Transactional
  public void deleteMe(String password, boolean clientDataDeleted)
      throws ConfirmationExpiredException {
    if (accessGuard.actor() instanceof Actor.SignedIn userAuthentication) {
      GammaUser me = userAuthentication.gammaUser();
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
      if (!hasPassword || isCurrentPassword(me, password)) {
        if (!this.clientRepository.getAllUserClients(me.id()).isEmpty() && !clientDataDeleted) {
          throw new ClientDataAcknowledgementRequiredException();
        }
        try {
          usableAdmin.assertUsableAdminRemainsWithout(me.id());
          this.dataDeletionRecorder.recordAccountDeletion(me);
          this.userRepository.delete(me.id());
        } catch (UserRepository.UserNotFoundException e) {
          throw new IllegalStateException();
        }
      } else {
        throw new IllegalArgumentException();
      }
    }
  }

  private boolean isCurrentPassword(GammaUser me, String password) {
    UnencryptedPassword unencryptedPassword;
    try {
      unencryptedPassword = new UnencryptedPassword(password);
    } catch (IllegalArgumentException e) {
      return false;
    }
    return this.userRepository.checkPassword(me.id(), unencryptedPassword);
  }

  public boolean hasPassword() {
    return this.userRepository.hasPassword(accessGuard.requireUser().gammaUser().id());
  }

  /**
   * Sets the signed in user's avatar.
   *
   * @return the version of the avatar it set, see {@link ImageUri#version()}
   */
  @Transactional
  public String setAvatar(Image image) throws ImageService.ImageCouldNotBeSavedException {
    if (accessGuard.actor() instanceof Actor.SignedIn userAuthentication) {
      GammaUser user = userAuthentication.gammaUser();
      LOGGER.info("Image has been attempted to be uploaded by the user " + user.id().value());
      ImageUri imageUri = this.imageService.saveImage(image);
      this.userRepository.save(user.withAvatarUri(imageUri));
      LOGGER.info("Image was successfully uploaded with the id: " + imageUri.value());
      return imageUri.version();
    } else {
      throw new ImageService.ImageCouldNotBeSavedException(
          "Could not find the authenticated user to upload the image");
    }
  }

  /**
   * Removes the signed in user's avatar.
   *
   * @return the version of the default avatar, which they have now
   */
  @Transactional
  public String deleteAvatar() throws ImageService.ImageCouldNotBeRemovedException {
    if (accessGuard.actor() instanceof Actor.SignedIn userAuthentication) {
      GammaUser user = userAuthentication.gammaUser();
      this.userRepository.save(user.withAvatarUri(null));
      // Physical removal is queued transactionally by the avatar-row trigger.
    }
    return ImageUri.defaultUserAvatar().version();
  }

  public static class ClientDataAcknowledgementRequiredException extends RuntimeException {}

  public record UserApprovedClientDTO(
      UUID clientUid,
      String name,
      String svDescription,
      String enDescription,
      List<String> scopes) {
    public UserApprovedClientDTO(Client client) {
      this(
          client.clientUid().value(),
          client.prettyName().value(),
          client.description().sv().value(),
          client.description().en().value(),
          client.scopes().stream().map(Enum::name).toList());
    }
  }

  public record AccountDeletionOverviewDTO(
      UUID userId,
      String cid,
      String firstName,
      List<String> officialClients,
      boolean hasClearedDeletionRecords,
      List<UnofficialClientOwnerDTO> unofficialClientOwners,
      List<String> ownedClients) {}

  private record OwnerContact(GammaUser owner, Email email, List<String> clients) {}

  public record UnofficialClientOwnerDTO(
      String name, String firstName, String email, List<String> clients) {}

  public record MyMembership(
      PostFacade.PostDTO post, GroupFacade.GroupDTO group, String unofficialPostName) {
    public MyMembership(UserMembership userMembership) {
      this(
          new PostFacade.PostDTO(userMembership.post()),
          new GroupFacade.GroupDTO(userMembership.group()),
          userMembership.unofficialPostName().value());
    }
  }

  public record MeDTO(
      String nick,
      String firstName,
      String lastName,
      String cid,
      String email,
      UUID id,
      int acceptanceYear,
      List<MyMembership> groups,
      String language,
      boolean isAdmin,
      boolean recoveryEmailUnverified) {
    public MeDTO(
        GammaUser user,
        List<MyMembership> groups,
        boolean isAdmin,
        boolean recoveryEmailUnverified) {
      this(
          user.nick().value(),
          user.firstName().value(),
          user.lastName().value(),
          user.cid().value(),
          user.extended().email().value(),
          user.id().value(),
          user.acceptanceYear().value(),
          groups,
          user.language().name(),
          isAdmin,
          recoveryEmailUnverified);
    }
  }

  public record UpdateMe(String nick, String firstName, String lastName, String language) {}

  public record UpdatePassword(String oldPassword, String newPassword, String confirmNewPassword) {}

  public static final class ConfirmationExpiredException extends Exception {}

  public static final class NewPasswordNotConfirmedException extends Exception {}

  public static final class PasswordIncorrectException extends Exception {}
}
