package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.authentication.CurrentActor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public final class AuthenticationExtractor implements CurrentActor {

  @Override
  public @Nullable GammaAuthentication current() {
    return getAuthentication();
  }

  public static @Nullable GammaAuthentication getAuthentication() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

    if (authentication == null || !authentication.isAuthenticated()) {
      return null;
    }

    if (authentication.getPrincipal() instanceof GammaAuthentication gammaAuthentication) {
      return gammaAuthentication;
    } else if (authentication.getDetails() instanceof GammaAuthentication gammaAuthentication) {
      return gammaAuthentication;
    } else {
      return null;
    }
  }
}
