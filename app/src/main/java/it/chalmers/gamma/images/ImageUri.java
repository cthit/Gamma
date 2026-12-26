package it.chalmers.gamma.images;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.jspecify.annotations.Nullable;

public record ImageUri(String value) implements Serializable {

  public ImageUri {
    if (value == null) {
      throw new NullPointerException("Image Uri cannot be null");
    } else if (!(value.endsWith(".png")
        || value.endsWith(".jpg")
        || value.endsWith(".gif")
        || value.endsWith(".jpeg"))) {
      throw new IllegalArgumentException("Image uri must end with .png, .jpg, .jpeg or .gif");
    }
  }

  public static @Nullable ImageUri orNull(@Nullable String value) {
    return value == null ? null : new ImageUri(value);
  }

  public String version() {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256").digest(this.value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 8);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is always available", e);
    }
  }

  public static ImageUri defaultGroupBanner() {
    return new ImageUri("default_group_banner.jpg");
  }

  public static ImageUri defaultGroupAvatar() {
    return new ImageUri("default_group_avatar.jpg");
  }

  private static final String DEFAULT_USER_VERSION = defaultUserAvatar().version();

  public static String userAvatarVersion(ImageUri avatar) {
    return avatar == null ? DEFAULT_USER_VERSION : avatar.version();
  }

  public static ImageUri defaultUserAvatar() {
    return new ImageUri("default_user_avatar.jpg");
  }
}
