package it.chalmers.gamma.accounts;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** The smallest real images. */
final class Pictures {

  private Pictures() {}

  static byte[] png() {
    return picture("png");
  }

  static byte[] jpeg() {
    return picture("jpg");
  }

  static byte[] gif() {
    return picture("gif");
  }

  /** A PNG of this many bytes. Image readers ignore what follows the end of a PNG. */
  static byte[] png(int bytes) {
    return Arrays.copyOf(png(), bytes);
  }

  private static byte[] picture(String format) {
    var bytes = new ByteArrayOutputStream();
    try {
      ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), format, bytes);
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    return bytes.toByteArray();
  }
}
