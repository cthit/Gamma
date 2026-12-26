package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.images.DefaultImages;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.Resource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Creates what is missing each time Gamma starts: the default images and an administrator, and
 * unless this is production also people, groups and clients to try things out with.
 */
@Component
class Bootstrap implements CommandLineRunner {
  private static final Logger LOGGER = LoggerFactory.getLogger(Bootstrap.class);

  private final DefaultImages defaultImages;
  private final FirstAdmin firstAdmin;
  private final MockDirectory mockDirectory;
  private final MockClients mockClients;

  /** Empty in production, unless it is told to mock. */
  private final Optional<MockData> mockData;

  Bootstrap(
      DefaultImages defaultImages,
      FirstAdmin firstAdmin,
      MockDirectory mockDirectory,
      MockClients mockClients,
      @Value("${application.production}") boolean production,
      @Value("${application.mocking:false}") boolean mocking,
      @Value("${application.mock-data-resource:classpath:/mock/mock.json}") Resource mockData) {
    this.defaultImages = defaultImages;
    this.firstAdmin = firstAdmin;
    this.mockDirectory = mockDirectory;
    this.mockClients = mockClients;
    if (!production || mocking) {
      this.mockData = Optional.of(MockData.read(mockData));
    } else {
      LOGGER.info("Not running mock...");
      this.mockData = Optional.empty();
    }
  }

  @Override
  public void run(String... arguments) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new PreAuthenticatedAuthenticationToken(new Caller.Gamma(), null, List.of()));
    try {
      this.defaultImages.addMissing();
      this.firstAdmin.create();
      this.mockData.ifPresent(mock -> {
        this.mockDirectory.create(mock);
        this.mockClients.createKeys();
        this.mockClients.create(mock.clients());
      });
    } catch (Throwable failure) {
      LOGGER.error("Gamma runs without some of what it creates when it starts", failure);
    } finally {
      SecurityContextHolder.clearContext();
    }
  }
}
