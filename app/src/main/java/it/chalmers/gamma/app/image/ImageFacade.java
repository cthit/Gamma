package it.chalmers.gamma.app.image;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.isSignedInUserMemberOfGroup;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.image.domain.Image;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.image.domain.UserAvatarRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ImageFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(ImageFacade.class);

  private final AccessGuard accessGuard;
  private final ImageService imageService;
  private final GroupRepository groupRepository;
  private final UserAvatarRepository userAvatarRepository;

  public ImageFacade(
      AccessGuard accessGuard,
      ImageService imageService,
      GroupRepository groupRepository,
      UserAvatarRepository userAvatarRepository) {
    this.accessGuard = accessGuard;
    this.imageService = imageService;
    this.groupRepository = groupRepository;
    this.userAvatarRepository = userAvatarRepository;
  }

  /**
   * Sets the group's banner.
   *
   * @return the banner and the group's version, as the change left them
   */
  public GroupImageChange setGroupBanner(UUID groupId, Image image)
      throws ImageService.ImageCouldNotBeSavedException {
    return setGroupImage(groupId, false, image);
  }

  public ImageDetails getGroupBanner(UUID groupId) {
    return getImageDetails(groupBannerUri(groupId));
  }

  private ImageUri groupBannerUri(UUID groupId) {
    Group group = this.groupRepository.get(new GroupId(groupId)).orElseThrow();
    return group.bannerUri().orElse(ImageUri.defaultGroupBanner());
  }

  /**
   * Removes the group's banner, if it has one of its own.
   *
   * @return the default banner, and the group's version after the change: none when it had no
   *     banner of its own
   */
  public GroupImageChange removeGroupBanner(UUID groupId) {
    return removeGroupImage(groupId, false);
  }

  /**
   * Sets the group's avatar.
   *
   * @return the avatar and the group's version, as the change left them
   */
  public GroupImageChange setGroupAvatar(UUID groupId, Image image)
      throws ImageService.ImageCouldNotBeSavedException {
    return setGroupImage(groupId, true, image);
  }

  public ImageDetails getGroupAvatar(UUID groupId) {
    return getImageDetails(groupAvatarUri(groupId));
  }

  private ImageUri groupAvatarUri(UUID groupId) {
    Group group = this.groupRepository.get(new GroupId(groupId)).orElseThrow();
    return group.avatarUri().orElse(ImageUri.defaultGroupAvatar());
  }

  /**
   * Removes the group's avatar, if it has one of its own.
   *
   * @return the default avatar, and the group's version after the change: none when it had no
   *     avatar of its own
   */
  public GroupImageChange removeGroupAvatar(UUID groupId) {
    return removeGroupImage(groupId, true);
  }

  private GroupImageChange setGroupImage(UUID groupId, boolean avatar, Image image)
      throws ImageService.ImageCouldNotBeSavedException {
    // Checked before the image is stored too, so that nothing is stored for someone who may not
    // change the group's images.
    requireGroupImageAccess(groupId);

    ImageUri imageUri = this.imageService.saveImage(image);
    GroupRepository.ImageChange change;
    try {
      change = writeGroupImage(groupId, avatar, Optional.of(imageUri));
    } catch (AccessGuard.AccessDeniedException | GroupNotFoundRuntimeException e) {
      // Refused before anything was written, such as for a member who was removed from the group
      // while the image was stored: nothing refers to the image.
      removeImage(imageUri);
      throw e;
    }
    change.replaced().ifPresent(this::removeImage);
    return GroupImageChange.of(change, avatar);
  }

  private GroupImageChange removeGroupImage(UUID groupId, boolean avatar) {
    Group group = requireGroupImageAccess(groupId);
    if ((avatar ? group.avatarUri() : group.bannerUri()).isEmpty()) {
      // Nothing is written: the group has the default image, as read here.
      return new GroupImageChange(defaultGroupImage(avatar).version(), OptionalInt.empty());
    }
    GroupRepository.ImageChange change = writeGroupImage(groupId, avatar, Optional.empty());
    change.replaced().ifPresent(this::removeImage);
    return GroupImageChange.of(change, avatar);
  }

  private static ImageUri defaultGroupImage(boolean avatar) {
    return avatar ? ImageUri.defaultGroupAvatar() : ImageUri.defaultGroupBanner();
  }

  /**
   * A change of a group's avatar or banner, as the change itself left the group. Never read again
   * once the change is written: another change may have come in between.
   *
   * @param imageVersion identifies the image the group has now, see {@link ImageUri#version()}
   * @param groupVersion the group's version after the change, which a group loaded at the version
   *     right before differs from only in this image; empty when nothing was changed
   */
  public record GroupImageChange(String imageVersion, OptionalInt groupVersion) {

    private static GroupImageChange of(GroupRepository.ImageChange change, boolean avatar) {
      return new GroupImageChange(
          change.image().orElseGet(() -> defaultGroupImage(avatar)).version(),
          OptionalInt.of(change.groupVersion()));
    }
  }

  /**
   * The group, once it is checked that the signed in user may change its images: admins and the
   * group's members. Checked before anything else, also before finding out that there is nothing to
   * change.
   *
   * @throws GroupNotFoundRuntimeException when there is no such group
   */
  private Group requireGroupImageAccess(UUID groupId) {
    Group group =
        this.groupRepository
            .get(new GroupId(groupId))
            .orElseThrow(GroupNotFoundRuntimeException::new);
    requireGroupImageAccess(group);
    return group;
  }

  private void requireGroupImageAccess(Group group) {
    accessGuard.requireEither(isAdmin(), isSignedInUserMemberOfGroup(group));
  }

  /**
   * Writes only the image, never the whole group: the group as the signed in user sees it leaves
   * out the members they may not see, such as locked users, and saving it would remove them.
   *
   * <p>Whether the signed in user may change the group's images is checked again with the group
   * locked, in the transaction that writes the image: a member removed meanwhile is refused, and
   * nothing is written.
   *
   * @throws AccessGuard.AccessDeniedException when they may no longer change them
   */
  private GroupRepository.ImageChange writeGroupImage(
      UUID groupId, boolean avatar, Optional<ImageUri> uri) {
    try {
      return avatar
          ? this.groupRepository.setAvatarUri(
              new GroupId(groupId), uri, this::requireGroupImageAccess)
          : this.groupRepository.setBannerUri(
              new GroupId(groupId), uri, this::requireGroupImageAccess);
    } catch (GroupRepository.GroupNotFoundException e) {
      throw new GroupNotFoundRuntimeException();
    }
  }

  /**
   * Deletes the file of an image that nothing refers to any more, once the change that let go of it
   * is written. A file that can't be deleted is left for {@code ImageRemovalJob}, which deletes
   * files that nothing refers to: the change itself went through.
   */
  private void removeImage(ImageUri imageUri) {
    try {
      this.imageService.removeImage(imageUri);
    } catch (ImageService.ImageCouldNotBeRemovedException e) {
      LOGGER.warn(
          "The image {} could not be deleted; it is left for the cleanup", imageUri.value());
    }
  }

  public ImageDetails getAvatar(UUID userId) {
    return getImageDetails(userAvatarUri(userId));
  }

  public String getAvatarVersion(UUID userId) {
    return userAvatarUri(userId).version();
  }

  private ImageUri userAvatarUri(UUID userId) {
    return this.userAvatarRepository
        .getAvatarUri(new UserId(userId))
        .orElse(ImageUri.defaultUserAvatar());
  }

  public void removeUserAvatar(UUID userId) {
    this.accessGuard.require(isAdmin());
    ImageUri avatarUri = this.userAvatarRepository.getAvatarUri(new UserId(userId)).orElseThrow();

    try {
      this.userAvatarRepository.removeAvatarUri(userId);
      this.imageService.removeImage(avatarUri);
    } catch (ImageService.ImageCouldNotBeRemovedException e) {
      throw new RuntimeException(e);
    }
  }

  public ImageDetails getSuperGroupAvatar(UUID superGroupId) {
    List<ImageUri> groupAvatars =
        this.groupRepository.getAllBySuperGroup(new SuperGroupId(superGroupId)).stream()
            .map(Group::avatarUri)
            .filter(Optional::isPresent)
            .map(Optional::get)
            .toList();

    ImageUri randomAvatar = null;
    if (!groupAvatars.isEmpty()) {
      int randomIndex = ThreadLocalRandom.current().nextInt(groupAvatars.size());
      randomAvatar = groupAvatars.get(randomIndex);
    }

    ImageUri image = randomAvatar != null ? randomAvatar : ImageUri.defaultGroupAvatar();

    return getImageDetails(image);
  }

  public ImageDetails getSuperGroupBanner(UUID superGroupId) {
    List<ImageUri> groupBanners =
        this.groupRepository.getAllBySuperGroup(new SuperGroupId(superGroupId)).stream()
            .map(Group::bannerUri)
            .filter(Optional::isPresent)
            .map(Optional::get)
            .toList();

    ImageUri randomBanner = null;
    if (!groupBanners.isEmpty()) {
      int randomIndex = ThreadLocalRandom.current().nextInt(groupBanners.size());
      randomBanner = groupBanners.get(randomIndex);
    }

    ImageUri image = randomBanner != null ? randomBanner : ImageUri.defaultGroupBanner();

    return getImageDetails(image);
  }

  private ImageDetails getImageDetails(ImageUri imageUri) {
    ImageService.ImageDetails image = this.imageService.getImage(imageUri);
    return new ImageDetails(image.data(), image.type(), imageUri.version());
  }

  /**
   * @param version identifies the image, see {@link ImageUri#version()}
   */
  public record ImageDetails(byte[] data, String imageType, String version) {}

  /** There is no such group. */
  public static class GroupNotFoundRuntimeException extends RuntimeException {}
}
