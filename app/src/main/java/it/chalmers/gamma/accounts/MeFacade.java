package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.Actor;
import it.chalmers.gamma.directory.PersonalProfile;
import it.chalmers.gamma.groups.MembershipQueries;
import it.chalmers.gamma.images.Image;
import it.chalmers.gamma.images.ImageService;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.UserRepository;
import it.chalmers.gamma.platform.StaleDomainObjectException;
import it.chalmers.gamma.signin.RecoverySettings;
import java.util.Optional;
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
  public void updateMe(Profile profile, Optional<Profile> loaded) {
    lockMe()
        .map(me -> {
          if (loaded.filter(shown -> !shown.equals(Profile.of(me))).isPresent()) {
            throw new StaleDomainObjectException();
          }
          return me.editProfile(
              new Nick(profile.nick),
              new FirstName(profile.firstName),
              new LastName(profile.lastName),
              Language.valueOf(profile.language));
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
    this.userRepository.setAvatar(user.id(), imageUri);
    LOGGER.info("Image was successfully uploaded with the id: " + imageUri.value());
    return imageUri.version();
  }

  @Transactional
  public String deleteAvatar() throws ImageService.ImageCouldNotBeRemovedException {
    lockMe().map(GammaUser::id).ifPresent(this.userRepository::removeAvatar);
    return ImageUri.defaultUserAvatar().version();
  }

  public record Profile(String nick, String firstName, String lastName, String language) {
    static Profile of(GammaUser user) {
      return new Profile(
          user.nick().value(),
          user.firstName().value(),
          user.lastName().value(),
          user.language().name());
    }
  }
}
