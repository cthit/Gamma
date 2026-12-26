package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.images.DefaultImages;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class BootstrapRunner {

  @Bean
  public CommandLineRunner runBootStrap(
      ApiKeyBootstrap apiKeyBootstrap,
      ClientBootstrap clientBootstrap,
      EnsureAnAdminUserBootstrap ensureAnAdminUserBootstrap,
      GroupBootstrap groupBootstrap,
      DefaultImages defaultImages,
      PostBootstrap postBootstrap,
      SuperGroupBootstrap superGroupBootstrap,
      UserBootstrap userBootstrap) {
    return args -> {
      try {
        SecurityContextHolder.createEmptyContext();
        SecurityContextHolder.getContext().setAuthentication(new BootstrapAuthenticated());

        defaultImages.addMissing();

        ensureAnAdminUserBootstrap.ensureAnAdminUser();

        userBootstrap.createUsers();
        postBootstrap.createPosts();
        superGroupBootstrap.createSuperGroups();
        groupBootstrap.createGroups();

        apiKeyBootstrap.ensureApiKeys();
        clientBootstrap.createClients();

        SecurityContextHolder.clearContext();
      } catch (Throwable throwable) {
        throwable.printStackTrace();
      }
    };
  }
}
