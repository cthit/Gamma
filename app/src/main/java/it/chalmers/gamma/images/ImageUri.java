package it.chalmers.gamma.images;

import it.chalmers.gamma.platform.Tokens;
import java.io.Serializable;
import org.jspecify.annotations.Nullable;

/** Where the file of an image is, within the {@link ImageStore}. */
public record ImageUri(String value) implements Serializable {

  public static final ImageUri DEFAULT_USER_AVATAR = new ImageUri("default_user_avatar.jpg");
  public static final ImageUri DEFAULT_GROUP_AVATAR = new ImageUri("default_group_avatar.jpg");
  public static final ImageUri DEFAULT_GROUP_BANNER = new ImageUri("default_group_banner.jpg");

  public ImageUri {
    if (!value.matches("(?s).*\\.(png|jpg|jpeg|gif)")) {
      throw new IllegalArgumentException("Image uri must end with .png, .jpg, .jpeg or .gif");
    }
  }

  public static @Nullable ImageUri orNull(@Nullable String value) {
    return value == null ? null : new ImageUri(value);
  }

  String extension() {
    return this.value.substring(this.value.lastIndexOf('.') + 1);
  }

  /** Is part of the address of an image, so that browsers can keep it until it is replaced. */
  public String version() {
    return Tokens.hash(this.value).substring(0, 16);
  }

  public static String userAvatarVersion(@Nullable ImageUri avatar) {
    return (avatar == null ? DEFAULT_USER_AVATAR : avatar).version();
  }
}
