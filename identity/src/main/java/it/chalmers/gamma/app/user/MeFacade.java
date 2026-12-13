package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.directory.MembershipQueries;
import it.chalmers.gamma.app.image.domain.Image;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.RecoverySettings;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.util.Optional;
import java.util.OptionalInt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MeFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(MeFacade.class);

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final RecoverySettings recoverySettings;
  private final MembershipQueries memberships;
  private final ImageService imageService;

  public MeFacade(
      AccessGuard accessGuard,
      UserRepository userRepository,
      RecoverySettings recoverySettings,
      MembershipQueries memberships,
      ImageService imageService) {
    this.accessGuard = accessGuard;
    this.userRepository = userRepository;
    this.recoverySettings = recoverySettings;
    this.memberships = memberships;
    this.imageService = imageService;
  }

  public PersonalProfile getMe() {
    if (!(accessGuard.actor() instanceof Actor.SignedIn signedIn)) {
      throw new IllegalCallerException("Can only be called by signed in sessions");
    }
    GammaUser user =
        userRepository.get(signedIn.userId()).orElseThrow(AccessGuard.AccessDeniedException::new);
    boolean isAdmin = signedIn.isAdmin();

    var groups = memberships.memberships(user.id());

    return new PersonalProfile(
        user, groups, isAdmin, this.recoverySettings.emailRecoveryRequiresVerification(user.id()));
  }

  @Transactional
  public void updateMe(UpdateMe updateMe) {
    lockMe()
        .map(me -> {
          if (updateMe.loadedVersion.isPresent()
              && updateMe.loadedVersion.getAsInt() != me.extended().version()) {
            throw new StaleDomainObjectException();
          }
          return me.editProfile(
              new Nick(updateMe.nick),
              new FirstName(updateMe.firstName),
              new LastName(updateMe.lastName),
              Language.valueOf(updateMe.language));
        })
        .ifPresent(this.userRepository::save);
  }

  private Optional<GammaUser> lockMe() {
    return accessGuard.actor() instanceof Actor.SignedIn signedIn
        ? userRepository.lockForChange(signedIn.userId())
        : Optional.empty();
  }

  @Transactional
  public String setAvatar(Image image) throws ImageService.ImageCouldNotBeSavedException {
    GammaUser user =
        lockMe()
            .orElseThrow(() ->
                new ImageService.ImageCouldNotBeSavedException(
                    "Could not find the authenticated user to upload the image"));
    LOGGER.info("Image has been attempted to be uploaded by the user " + user.id().value());
    ImageUri imageUri = this.imageService.saveImage(image);
    this.userRepository.save(user.withAvatarUri(imageUri));
    LOGGER.info("Image was successfully uploaded with the id: " + imageUri.value());
    return imageUri.version();
  }

  @Transactional
  public String deleteAvatar() throws ImageService.ImageCouldNotBeRemovedException {
    lockMe().map(me -> me.withAvatarUri(null)).ifPresent(this.userRepository::save);
    return ImageUri.defaultUserAvatar().version();
  }

  public record UpdateMe(
      String nick, String firstName, String lastName, String language, OptionalInt loadedVersion) {}
}
