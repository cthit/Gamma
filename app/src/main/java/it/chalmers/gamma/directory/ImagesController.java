package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.GroupId;
import it.chalmers.gamma.groups.GroupImages;
import it.chalmers.gamma.groups.GroupImages.Kind;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.images.ImageStore;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.images.StoredImage;
import it.chalmers.gamma.people.People;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The pictures of people and groups, for anyone. A page asks for the version it knows. If that is
 * the present one, browsers may keep the image, since another image would have another address.
 */
@RestController
@RequestMapping("/images")
public class ImagesController {

  private static final CacheControl VERSIONED_CACHE_CONTROL =
      CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();
  private static final CacheControl UNVERSIONED_CACHE_CONTROL =
      CacheControl.noCache().cachePublic();

  private final GroupImages groupImages;
  private final People people;
  private final ImageStore images;

  ImagesController(GroupImages groupImages, People people, ImageStore images) {
    this.groupImages = groupImages;
    this.people = people;
    this.images = images;
  }

  @GetMapping("/user/avatar/{id}")
  ResponseEntity<byte[]> getUserAvatar(
      @PathVariable("id") UUID id, @RequestParam(value = "v", required = false) String version) {
    var avatar = this.people.avatar(new UserId(id)).orElse(ImageUri.DEFAULT_USER_AVATAR);
    return versionedImage(this.images.read(avatar), version);
  }

  @GetMapping("/group/avatar/{id}")
  ResponseEntity<byte[]> getGroupAvatar(
      @PathVariable("id") UUID id, @RequestParam(value = "v", required = false) String version) {
    return versionedImage(this.groupImages.ofGroup(new GroupId(id), Kind.AVATAR), version);
  }

  @GetMapping("/group/avatar/default")
  ResponseEntity<byte[]> getDefaultGroupAvatar(
      @RequestParam(value = "v", required = false) String version) {
    return versionedImage(this.images.read(ImageUri.DEFAULT_GROUP_AVATAR), version);
  }

  @GetMapping("/group/banner/{id}")
  ResponseEntity<byte[]> getGroupBanner(
      @PathVariable("id") UUID id, @RequestParam(value = "v", required = false) String version) {
    return versionedImage(this.groupImages.ofGroup(new GroupId(id), Kind.BANNER), version);
  }

  @GetMapping("/super-group/avatar/{id}")
  ResponseEntity<byte[]> getSuperGroupAvatar(@PathVariable("id") UUID id) {
    return uncachedImage(this.groupImages.ofSuperGroup(new SuperGroupId(id), Kind.AVATAR));
  }

  @GetMapping("/super-group/banner/{id}")
  ResponseEntity<byte[]> getSuperGroupBanner(@PathVariable("id") UUID id) {
    return uncachedImage(this.groupImages.ofSuperGroup(new SuperGroupId(id), Kind.BANNER));
  }

  private static ResponseEntity<byte[]> versionedImage(StoredImage image, String requestedVersion) {
    CacheControl cacheControl =
        image.version().equals(requestedVersion)
            ? VERSIONED_CACHE_CONTROL
            : UNVERSIONED_CACHE_CONTROL;

    return ResponseEntity.ok()
        .contentType(mediaType(image))
        .cacheControl(cacheControl)
        .eTag(image.version())
        .body(image.bytes());
  }

  /** A super group shows the image of any of its groups, a new one each time. */
  private static ResponseEntity<byte[]> uncachedImage(StoredImage image) {
    return ResponseEntity.ok()
        .contentType(mediaType(image))
        .cacheControl(CacheControl.noStore())
        .body(image.bytes());
  }

  private static MediaType mediaType(StoredImage image) {
    return switch (image.extension()) {
      case "jpg", "jpeg" -> MediaType.IMAGE_JPEG;
      case "png" -> MediaType.IMAGE_PNG;
      default -> MediaType.IMAGE_GIF;
    };
  }
}
