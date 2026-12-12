package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.adapter.secondary.image.ImagePaths;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

@Component
public class MiscBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(MiscBootstrap.class);

  private final ImagePaths paths;
  private final List<Resource> defaults;

  public MiscBootstrap(
      ImagePaths paths,
      @Value("classpath:/image/default_user_avatar.jpg") Resource defaultUserAvatar,
      @Value("classpath:/image/default_group_avatar.jpg") Resource defaultGroupAvatar,
      @Value("classpath:/image/default_group_banner.jpg") Resource defaultGroupBanner) {
    this.paths = paths;
    this.defaults = List.of(defaultUserAvatar, defaultGroupAvatar, defaultGroupBanner);
  }

  public void runImageBootstrap() {
    this.defaults.forEach(this::assureFileExistsInUpload);
  }

  private void assureFileExistsInUpload(Resource resource) {
    try {
      Path targetFile = this.paths.resolve(resource.getFilename());
      if (Files.exists(targetFile)) {
        return;
      }
      LOGGER.info("Creating missing default image {}", targetFile);
      Files.createDirectories(targetFile.getParent());
      // Read through the stream: getFile() fails when the resource is inside a packaged jar.
      try (InputStream in = resource.getInputStream()) {
        Files.copy(in, targetFile);
      }
    } catch (IOException e) {
      LOGGER.warn("Could not copy: " + resource.getFilename(), e);
    }
  }
}
