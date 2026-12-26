package it.chalmers.gamma.groups;

import static it.chalmers.gamma.access.AccessGuard.isAdmin;
import static it.chalmers.gamma.access.AccessGuard.isSignedInUser;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.GroupImageQueries.Images;
import it.chalmers.gamma.images.ImageStore;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.images.StoredImage;
import it.chalmers.gamma.people.People;
import java.io.IOException;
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
  private final ImageStore imageService;
  private final GroupRepository groupRepository;
  private final GroupImageQueries groupImages;
  private final People userAvatars;

  public ImageFacade(
      AccessGuard accessGuard,
      ImageStore imageService,
      GroupRepository groupRepository,
      People userAvatars,
      GroupImageQueries groupImages) {
    this.accessGuard = accessGuard;
    this.imageService = imageService;
    this.groupRepository = groupRepository;
    this.groupImages = groupImages;
    this.userAvatars = userAvatars;
  }

  public GroupImageChange setGroupBanner(UUID groupId, byte[] image) {
    return setGroupImage(groupId, false, image);
  }

  public StoredImage getGroupBanner(UUID groupId) {
    Images images = groupImages.imagesOf(new GroupId(groupId)).orElseThrow();
    return this.imageService.read(images.banner().orElse(ImageUri.DEFAULT_GROUP_BANNER));
  }

  public GroupImageChange removeGroupBanner(UUID groupId) {
    return removeGroupImage(groupId, false);
  }

  public GroupImageChange setGroupAvatar(UUID groupId, byte[] image) {
    return setGroupImage(groupId, true, image);
  }

  public StoredImage getGroupAvatar(UUID groupId) {
    Images images = groupImages.imagesOf(new GroupId(groupId)).orElseThrow();
    return this.imageService.read(images.avatar().orElse(ImageUri.DEFAULT_GROUP_AVATAR));
  }

  public StoredImage getDefaultGroupAvatar() {
    return this.imageService.read(ImageUri.DEFAULT_GROUP_AVATAR);
  }

  public GroupImageChange removeGroupAvatar(UUID groupId) {
    return removeGroupImage(groupId, true);
  }

  private GroupImageChange setGroupImage(UUID groupId, boolean avatar, byte[] image) {
    requireGroupImageAccess(groupId);

    ImageUri imageUri = this.imageService.save(image);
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
    return avatar ? ImageUri.DEFAULT_GROUP_AVATAR : ImageUri.DEFAULT_GROUP_BANNER;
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
      this.imageService.remove(imageUri);
    } catch (IOException e) {
      LOGGER.warn(
          "The image {} could not be deleted; it is left for the cleanup", imageUri.value());
    }
  }

  public StoredImage getAvatar(UUID userId) {
    return this.imageService.read(userAvatarUri(userId));
  }

  public String getAvatarVersion(UUID userId) {
    return userAvatarUri(userId).version();
  }

  private ImageUri userAvatarUri(UUID userId) {
    return this.userAvatars.avatar(new UserId(userId)).orElse(ImageUri.DEFAULT_USER_AVATAR);
  }

  public StoredImage getSuperGroupAvatar(UUID superGroupId) {
    return superGroupImage(superGroupId, Images::avatar, ImageUri.DEFAULT_GROUP_AVATAR);
  }

  public StoredImage getSuperGroupBanner(UUID superGroupId) {
    return superGroupImage(superGroupId, Images::banner, ImageUri.DEFAULT_GROUP_BANNER);
  }

  private StoredImage superGroupImage(
      UUID id, Function<Images, Optional<ImageUri>> select, ImageUri fallback) {
    List<ImageUri> images =
        groupImages.uploadsOf(new SuperGroupId(id)).stream()
            .flatMap(pair -> select.apply(pair).stream())
            .toList();
    return this.imageService.read(
        images.isEmpty()
            ? fallback
            : images.get(ThreadLocalRandom.current().nextInt(images.size())));
  }

  public static class GroupNotFoundRuntimeException extends RuntimeException {}
}
