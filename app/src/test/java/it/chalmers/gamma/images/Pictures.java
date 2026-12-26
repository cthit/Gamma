package it.chalmers.gamma.images;

import static java.nio.charset.StandardCharsets.UTF_8;

import it.chalmers.gamma.testing.Page;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import javax.imageio.ImageIO;

/** Small real pictures, and what is in the upload folder. */
final class Pictures {

  static final int TWO_MEBIBYTES = 2 * 1024 * 1024;

  private Pictures() {}

  /** A picture that is different for every colour. The format is png, jpg or gif. */
  static byte[] picture(String format, int colour) {
    var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
    image.setRGB(0, 0, colour);
    var bytes = new ByteArrayOutputStream();
    try {
      if (!ImageIO.write(image, format, bytes)) throw new IllegalArgumentException(format);
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    return bytes.toByteArray();
  }

  static byte[] png(int colour) {
    return picture("png", colour);
  }

  /** A picture with nothing after its end, so that the file has exactly this size. */
  static byte[] pngOfSize(int size) {
    return Arrays.copyOf(png(1), size);
  }

  static boolean shows(Page page, byte[] picture) {
    return page.status() == 200 && page.body().equals(new String(picture, UTF_8));
  }

  /** What people uploaded: every file that is in a folder of its own. */
  static List<String> uploaded(Path uploads) {
    try (var files = Files.walk(uploads)) {
      return files
          .filter(Files::isRegularFile)
          .map(uploads::relativize)
          .filter(file -> file.getNameCount() > 1)
          .map(Path::toString)
          .sorted()
          .toList();
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
  }

  static void deleteUploaded(Path uploads) throws IOException {
    try (var files = Files.walk(uploads)) {
      for (var file :
          files
              .filter(file -> !file.equals(uploads))
              .filter(file -> !file.getFileName().toString().startsWith("default_"))
              .sorted(Comparator.reverseOrder())
              .toList()) {
        Files.delete(file);
      }
    }
  }
}
