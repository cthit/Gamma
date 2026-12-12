package it.chalmers.gamma.adapter.secondary.image;

import it.chalmers.gamma.app.image.domain.Image;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
public class LocalImageService implements ImageService {

  private static final Logger LOGGER = LoggerFactory.getLogger(LocalImageService.class);

  private final ImagePaths paths;
  private final DataSize maxImageSize;

  public LocalImageService(
      ImagePaths paths, @Value("${spring.servlet.multipart.max-file-size}") DataSize maxImageSize) {
    this.paths = paths;
    this.maxImageSize = maxImageSize;
  }

  @Override
  public ImageUri saveImage(Image image) throws ImageCouldNotBeSavedException {
    if (!(image instanceof ImageFile file)) {
      throw new IllegalArgumentException("Image not of type ImageFile");
    }

    ImageFile.Type type = this.checkIfValidImageContent(file);

    // The name is random and the extension follows the checked type, so nothing the uploader
    // chose ends up in the path.
    ImageUri uri = new ImageUri(UUID.randomUUID() + "/file." + type.extension());
    Path filePath;
    try {
      filePath = this.paths.storedImage(uri);
      if (!filePath.getParent().toFile().mkdirs()) {
        throw new ImageCouldNotBeSavedException("File folder could not be created");
      }
    } catch (IOException e) {
      throw new ImageCouldNotBeSavedException("File folder could not be created", e);
    }

    try {
      Files.write(filePath, file.bytes(), StandardOpenOption.CREATE_NEW);
    } catch (FileAlreadyExistsException e) {
      throw new ImageCouldNotBeSavedException("(1) File could not be created");
    } catch (IOException e) {
      throw new ImageCouldNotBeSavedException("(2) File could not be created", e);
    }

    LOGGER.info("Image {} was uploaded.", uri.value());

    return uri;
  }

  @Override
  public void removeImage(ImageUri imageUri) throws ImageCouldNotBeRemovedException {
    try {
      Path file = this.paths.resolve(imageUri.value());
      Files.deleteIfExists(file);
      // The UUID directory is private to this upload. Keep it if it is not empty.
      if (!file.getParent().equals(this.paths.directory())) {
        try {
          Files.deleteIfExists(file.getParent());
        } catch (DirectoryNotEmptyException ignored) {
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
          Files.readAllBytes(this.paths.storedImage(imageUri)), getType(imageUri));
    } catch (IOException e) {
      LOGGER.error("Could not read image {}", imageUri.value(), e);
      return null;
    }
  }

  private String getType(ImageUri imageUri) {
    return imageUri.value().substring(imageUri.value().lastIndexOf('.') + 1);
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
