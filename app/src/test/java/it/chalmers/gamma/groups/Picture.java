package it.chalmers.gamma.groups;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** A small image file. */
record Picture(byte[] bytes) {

  static Picture jpg(int color) {
    return of("jpg", color);
  }

  static Picture png(int color) {
    return of("png", color);
  }

  static Picture gif(int color) {
    return of("gif", color);
  }

  private static Picture of(String format, int color) {
    var image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) image.setRGB(x, y, color);
    var out = new ByteArrayOutputStream();
    try {
      ImageIO.write(image, format, out);
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    return new Picture(out.toByteArray());
  }

  /** The same image, followed by zeros until the file is this large. */
  Picture paddedTo(int size) {
    return new Picture(Arrays.copyOf(this.bytes, size));
  }

  /** The bytes in the form that the body of a page has in tests. */
  String asBody() {
    return new String(this.bytes, StandardCharsets.UTF_8);
  }
}
