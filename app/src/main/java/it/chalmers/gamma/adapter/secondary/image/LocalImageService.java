package it.chalmers.gamma.adapter.secondary.image;

import it.chalmers.gamma.app.image.domain.Image;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.util.unit.DataSize;

@Component
public class LocalImageService implements ImageService {

  private static final Logger LOGGER = LoggerFactory.getLogger(LocalImageService.class);

  private final String relativePath;
  private final DataSize maxImageSize;

  public LocalImageService(
      @Value("${application.files.path}") String relativePath,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxImageSize) {
    this.relativePath = relativePath;
    this.maxImageSize = maxImageSize;
  }

  public ImageUri saveImage(Image image) throws ImageCouldNotBeSavedException {
    if (!(image instanceof ImageFile file)) {
      throw new IllegalArgumentException("Image not of type ImageFile");
    }

    ImageFile.Type type = this.checkIfValidImageContent(file);

    // The name is random and the extension follows the checked type, so nothing the uploader
    // chose ends up in the path.
    String filePathString = UUID.randomUUID() + "/file." + type.extension();

    File filePath = new File(this.relativePath + filePathString);

    File fileFolderPath = new File(filePath.getParent());
    if (!fileFolderPath.mkdirs()) {
      throw new ImageCouldNotBeSavedException("File folder could not be created");
    }

    try {
      if (!filePath.createNewFile()) {
        throw new ImageCouldNotBeSavedException("(1) File could not be created");
      }

      try (OutputStream fos = Files.newOutputStream(Path.of(filePath.getPath()))) {
        fos.write(file.bytes());
      }

    } catch (IOException e) {
      throw new ImageCouldNotBeSavedException("(2) File could not be created", e);
    }

    LOGGER.info("Image {} was uploaded.", filePathString);

    return new ImageUri(filePathString);
  }

  public void removeImage(ImageUri imageUri) throws ImageCouldNotBeRemovedException {
    Path directory = Path.of(this.relativePath).toAbsolutePath().normalize();
    Path file = directory.resolve(imageUri.value()).normalize();
    if (!file.startsWith(directory) || file.equals(directory)) {
      throw new ImageCouldNotBeRemovedException();
    }
    try {
      Files.deleteIfExists(file);
      // The UUID directory is private to this upload. Keep it if it is not empty.
      if (!file.getParent().equals(directory)) {
        try {
          Files.deleteIfExists(file.getParent());
        } catch (java.nio.file.DirectoryNotEmptyException ignored) {
          // Another file still uses this directory.
        }
      }
    } catch (IOException e) {
      throw new ImageCouldNotBeRemovedException();
    }
  }

  @Override
  public ImageDetails getImage(ImageUri imageUri) {
    try {
      return new ImageDetails(
          StreamUtils.copyToByteArray(
              Files.newInputStream(Paths.get(this.relativePath + imageUri.value()))),
          getType(imageUri));
    } catch (IOException e) {
      e.printStackTrace();
      return null;
    }
  }

  private String getType(ImageUri imageUri) {
    String[] split = imageUri.value().split("\\.");
    return split[split.length - 1];
  }

  private ImageFile.Type checkIfValidImageContent(ImageFile file)
      throws ImageCouldNotBeSavedException {
    if (file.bytes().length > this.maxImageSize.toBytes()) {
      throw new ImageCouldNotBeSavedException(
          "Image size exceeds the limit of " + this.maxImageSize.toMegabytes() + "MB");
    }

    ImageFile.Type type =
        file.type()
            .orElseThrow(() -> new ImageCouldNotBeSavedException("Image content type not valid"));

    try (InputStream is = new ByteArrayInputStream(file.bytes())) {
      if (ImageIO.read(is) == null) {
        throw new ImageCouldNotBeSavedException("Image content not valid");
      }
    } catch (IOException e) {
      throw new ImageCouldNotBeSavedException("Image content not valid");
    }
    return type;
  }
}
