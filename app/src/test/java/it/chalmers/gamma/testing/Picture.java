package it.chalmers.gamma.testing;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import javax.imageio.ImageIO;

/** A small image file. */
public record Picture(byte[] bytes) {

  /** The versions of the default images. */
  public static final String NO_AVATAR = versionOf("default_user_avatar.jpg");

  public static final String NO_GROUP_AVATAR = versionOf("default_group_avatar.jpg");
  public static final String NO_GROUP_BANNER = versionOf("default_group_banner.jpg");

  /** The {@code ?v=} in the address of an image, which browsers keep for a year. */
  public static String versionOf(String file) {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256").digest(file.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 8);
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  public static Picture jpg(int color) {
    return of("jpg", color);
  }

  public static Picture png(int color) {
    return of("png", color);
  }

  public static Picture gif(int color) {
    return of("gif", color);
  }

  private static Picture of(String format, int color) {
    var image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) image.setRGB(x, y, color);
    var bytes = new ByteArrayOutputStream();
    try {
      if (!ImageIO.write(image, format, bytes)) throw new IllegalArgumentException(format);
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    return new Picture(bytes.toByteArray());
  }

  /** The same image in a file of this size. Image readers ignore what follows the end. */
  public Picture paddedTo(int size) {
    return new Picture(Arrays.copyOf(this.bytes, size));
  }

  public boolean isShownBy(Page page) {
    return page.status() == 200 && Arrays.equals(this.bytes, page.bytes());
  }
}
