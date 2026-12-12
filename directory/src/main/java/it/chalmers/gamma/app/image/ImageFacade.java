package it.chalmers.gamma.app.image;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.isSignedInUser;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.image.GroupImageQueries.Images;
import it.chalmers.gamma.app.image.domain.Image;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.UserAvatarRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ImageFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(ImageFacade.class);

  private final AccessGuard accessGuard;
  private final ImageService imageService;
  private final GroupRepository groupRepository;
  private final GroupImageQueries groupImages;
  private final UserAvatarRepository userAvatarRepository;

  public ImageFacade(
      AccessGuard accessGuard,
      ImageService imageService,
      GroupRepository groupRepository,
      UserAvatarRepository userAvatarRepository,
      GroupImageQueries groupImages) {
    this.accessGuard = accessGuard;
    this.imageService = imageService;
    this.groupRepository = groupRepository;
    this.groupImages = groupImages;
    this.userAvatarRepository = userAvatarRepository;
  }

  public GroupImageChange setGroupBanner(UUID groupId, Image image)
      throws ImageService.ImageCouldNotBeSavedException {
    return setGroupImage(groupId, false, image);
  }

  public ImageDetails getGroupBanner(UUID groupId) {
    Images images = groupImages.imagesOf(new GroupId(groupId)).orElseThrow();
    return getImageDetails(images.banner().orElse(ImageUri.defaultGroupBanner()));
  }

  public GroupImageChange removeGroupBanner(UUID groupId) {
    return removeGroupImage(groupId, false);
  }

  public GroupImageChange setGroupAvatar(UUID groupId, Image image)
      throws ImageService.ImageCouldNotBeSavedException {
    return setGroupImage(groupId, true, image);
  }

  public ImageDetails getGroupAvatar(UUID groupId) {
    Images images = groupImages.imagesOf(new GroupId(groupId)).orElseThrow();
    return getImageDetails(images.avatar().orElse(ImageUri.defaultGroupAvatar()));
  }

  public ImageDetails getDefaultGroupAvatar() {
    return getImageDetails(ImageUri.defaultGroupAvatar());
  }

  public GroupImageChange removeGroupAvatar(UUID groupId) {
    return removeGroupImage(groupId, true);
  }

  private GroupImageChange setGroupImage(UUID groupId, boolean avatar, Image image)
      throws ImageService.ImageCouldNotBeSavedException {
    requireGroupImageAccess(groupId);

    ImageUri imageUri = this.imageService.saveImage(image);
    GroupRepository.ImageChange change;
    try {
      change = writeGroupImage(groupId, avatar, Optional.of(imageUri));
    } catch (AccessGuard.AccessDeniedException | GroupNotFoundRuntimeException e) {
      removeImage(imageUri);
      throw e;
    }
    return GroupImageChange.of(change, avatar);
  }

  private GroupImageChange removeGroupImage(UUID groupId, boolean avatar) {
    Group group = requireGroupImageAccess(groupId);
    if ((avatar ? group.avatarUri() : group.bannerUri()).isEmpty()) {
      return new GroupImageChange(defaultGroupImage(avatar).version(), OptionalInt.empty());
    }
    GroupRepository.ImageChange change = writeGroupImage(groupId, avatar, Optional.empty());
    return GroupImageChange.of(change, avatar);
  }

  private static ImageUri defaultGroupImage(boolean avatar) {
    return avatar ? ImageUri.defaultGroupAvatar() : ImageUri.defaultGroupBanner();
  }

  public record GroupImageChange(String imageVersion, OptionalInt groupVersion) {

    private static GroupImageChange of(GroupRepository.ImageChange change, boolean avatar) {
      return new GroupImageChange(
          change.image().orElseGet(() -> defaultGroupImage(avatar)).version(),
          OptionalInt.of(change.groupVersion()));
    }
  }

  private Group requireGroupImageAccess(UUID groupId) {
    Group group =
        this.groupRepository
            .get(new GroupId(groupId))
            .orElseThrow(GroupNotFoundRuntimeException::new);
    requireGroupImageAccess(group);
    return group;
  }

  private void requireGroupImageAccess(Group group) {
    accessGuard.requireEither(isAdmin(), isSignedInUser(group::hasMember));
  }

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
    this.userAvatarRepository.getAvatarUri(new UserId(userId)).orElseThrow();
    this.userAvatarRepository.removeAvatarUri(userId);
  }

  public ImageDetails getSuperGroupAvatar(UUID superGroupId) {
    return superGroupImage(superGroupId, Images::avatar, ImageUri.defaultGroupAvatar());
  }

  public ImageDetails getSuperGroupBanner(UUID superGroupId) {
    return superGroupImage(superGroupId, Images::banner, ImageUri.defaultGroupBanner());
  }

  private ImageDetails superGroupImage(
      UUID id, Function<Images, Optional<ImageUri>> select, ImageUri fallback) {
    List<ImageUri> images =
        groupImages.uploadsOf(new SuperGroupId(id)).stream()
            .flatMap(pair -> select.apply(pair).stream())
            .toList();
    return getImageDetails(
        images.isEmpty()
            ? fallback
            : images.get(ThreadLocalRandom.current().nextInt(images.size())));
  }

  private ImageDetails getImageDetails(ImageUri imageUri) {
    ImageService.ImageDetails image = this.imageService.getImage(imageUri);
    return new ImageDetails(image.data(), image.type(), imageUri.version());
  }

  public record ImageDetails(byte[] data, String imageType, String version) {}

  public static class GroupNotFoundRuntimeException extends RuntimeException {}
}
