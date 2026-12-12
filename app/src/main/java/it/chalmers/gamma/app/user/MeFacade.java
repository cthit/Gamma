package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.UserMembership;
import it.chalmers.gamma.app.image.domain.Image;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserRepository;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MeFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(MeFacade.class);

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final GroupRepository groupRepository;
  private final ImageService imageService;

  public MeFacade(
      AccessGuard accessGuard,
      UserRepository userRepository,
      GroupRepository groupRepository,
      ImageService imageService) {
    this.accessGuard = accessGuard;
    this.userRepository = userRepository;
    this.groupRepository = groupRepository;
    this.imageService = imageService;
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
}
