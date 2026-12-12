package it.chalmers.gamma.adapter.secondary.image;

import it.chalmers.gamma.app.image.domain.ImageUri;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ImagePaths {
  private final Path directory;
  private final String uploadPrefix;

  public ImagePaths(@Value("${application.files.path}") String configuredPath) {
    this.uploadPrefix = configuredPath;
    this.directory = Path.of(configuredPath).toAbsolutePath().normalize();
  }

  Path directory() {
    return this.directory;
  }

  public Path resolve(String name) throws IOException {
    Path file = this.directory.resolve(name).normalize();
    if (!file.startsWith(this.directory) || file.equals(this.directory)) {
      throw new IOException("Invalid image path");
    }
    return file;
  }

  Path storedImage(ImageUri uri) throws IOException {
    resolve(uri.value());
    return Path.of(this.uploadPrefix + uri.value());
  }

  Stream<String> uploadsBefore(Instant before) throws IOException {
    if (!Files.isDirectory(this.directory)) {
      return Stream.empty();
    }
    return Files.find(
            this.directory,
            2,
            (path, attributes) ->
                attributes.isRegularFile()
                    && attributes.lastModifiedTime().toInstant().isBefore(before))
        .map(this.directory::relativize)
        .filter(ImagePaths::isUpload)
        .map(Path::toString);
  }

  private static boolean isUpload(Path relative) {
    if (relative.isAbsolute() || relative.getNameCount() != 2) {
      return false;
    }
    try {
      UUID.fromString(relative.getName(0).toString());
      return true;
    } catch (IllegalArgumentException ignored) {
      return false;
    }
  }
}
