package it.chalmers.gamma.images;

import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** What people and groups without an image of their own are shown with. */
@Component
public class DefaultImages {

  private static final Logger LOGGER = LoggerFactory.getLogger(DefaultImages.class);
  private static final List<ImageUri> ALL =
      List.of(
          ImageUri.DEFAULT_USER_AVATAR,
          ImageUri.DEFAULT_GROUP_AVATAR,
          ImageUri.DEFAULT_GROUP_BANNER);

  private final ImageStore images;

  DefaultImages(ImageStore images) {
    this.images = images;
  }

  /** Those that exist are left, as an installation can have replaced them. */
  public void addMissing() {
    for (var image : ALL) {
      try (var content = new ClassPathResource("image/" + image.value()).getInputStream()) {
        this.images.addDefault(image.value(), content);
      } catch (IOException e) {
        LOGGER.warn("Could not copy: {}", image.value(), e);
      }
    }
  }
}
