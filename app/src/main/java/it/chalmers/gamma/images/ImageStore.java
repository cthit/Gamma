package it.chalmers.gamma.images;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
public class ImageStore {

  private static final Logger LOGGER = LoggerFactory.getLogger(ImageStore.class);

  private final String prefix;
  private final Path directory;
  private final DataSize maxSize;

  ImageStore(
      @Value("${application.files.path}") String path,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxSize) {
    this.prefix = path;
    this.directory = Path.of(path).toAbsolutePath().normalize();
    this.maxSize = maxSize;
  }

  public DataSize maxSize() {
    return this.maxSize;
  }

  public static class NotSaved extends RuntimeException {
    NotSaved(String reason) {
      super(reason);
    }

    NotSaved(String reason, Throwable cause) {
      super(reason, cause);
    }
  }

  public ImageUri save(byte[] file) {
    if (file.length > this.maxSize.toBytes()) {
      throw new NotSaved("It is larger than " + this.maxSize.toMegabytes() + "MB");
    }
    var type = ImageType.of(file).orElseThrow(() -> new NotSaved("It is not an image"));
    checkReadable(file);
    var uri = new ImageUri(UUID.randomUUID() + "/file." + type.extension());
    try {
      var target = pathWithConfiguredPrefix(uri);
      Files.createDirectories(target.getParent());
      Files.write(target, file, StandardOpenOption.CREATE_NEW);
    } catch (IOException e) {
      throw new NotSaved("It could not be written", e);
    }
    LOGGER.info("Image {} was uploaded.", uri.value());
    return uri;
  }

  private static void checkReadable(byte[] file) {
    try (var content = new ByteArrayInputStream(file)) {
      if (ImageIO.read(content) == null) throw new NotSaved("It is not a readable image");
    } catch (IOException e) {
      throw new NotSaved("It is not a readable image", e);
    }
  }

  public StoredImage read(ImageUri uri) {
    try {
      return new StoredImage(
          Files.readAllBytes(pathWithConfiguredPrefix(uri)), uri.extension(), uri.version());
    } catch (IOException e) {
      throw new IllegalStateException("Could not read image " + uri.value(), e);
    }
  }

  public void remove(ImageUri uri) throws IOException {
    var file = resolveInsideUploadDirectory(uri.value());
    Files.deleteIfExists(file);
    if (file.getParent().equals(this.directory)) return;
    try {
      Files.deleteIfExists(file.getParent());
    } catch (DirectoryNotEmptyException othersLeft) {
      LOGGER.debug("{} has more files", file.getParent());
    }
  }

  void addDefault(String name, InputStream content) throws IOException {
    var file = resolveInsideUploadDirectory(name);
    if (Files.exists(file)) return;
    LOGGER.info("Creating missing default image {}", file);
    Files.createDirectories(file.getParent());
    Files.copy(content, file);
  }

  Stream<String> uploadsBefore(Instant then) throws IOException {
    if (!Files.isDirectory(this.directory)) return Stream.empty();
    return Files.find(
            this.directory,
            2,
            (path, file) ->
                file.isRegularFile() && file.lastModifiedTime().toInstant().isBefore(then))
        .map(this.directory::relativize)
        .filter(ImageStore::isUpload)
        .map(Path::toString);
  }

  private static boolean isUpload(Path relative) {
    if (relative.getNameCount() != 2) return false;
    try {
      UUID.fromString(relative.getName(0).toString());
      return true;
    } catch (IllegalArgumentException notAnUpload) {
      return false;
    }
  }

  private Path resolveInsideUploadDirectory(String name) throws IOException {
    var file = this.directory.resolve(name).normalize();
    if (!file.startsWith(this.directory) || file.equals(this.directory)) {
      throw new IOException("Invalid image path");
    }
    return file;
  }

  private Path pathWithConfiguredPrefix(ImageUri uri) throws IOException {
    resolveInsideUploadDirectory(uri.value());
    return Path.of(this.prefix + uri.value());
  }
}
