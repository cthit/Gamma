package it.chalmers.gamma.images;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The files that people uploaded. Each is in a folder of its own, unlike the default images. */
final class Uploads {

  private Uploads() {}

  static List<String> in(Path uploads) {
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
}
