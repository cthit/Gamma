package it.chalmers.gamma.images;

import it.chalmers.gamma.testing.Picture;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

final class Uploads {

  private Uploads() {}

  static Path createImageBeside(Path uploads) throws IOException {
    return Files.write(
        uploads.resolveSibling("outside.png"),
        Picture.png(1).bytes(),
        StandardOpenOption.CREATE_NEW);
  }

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
