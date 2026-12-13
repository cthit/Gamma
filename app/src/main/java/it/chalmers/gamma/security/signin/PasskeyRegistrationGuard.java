package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.signin.PasskeyRegistration;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public final class PasskeyRegistrationGuard implements PasskeyRegistration.Session {
  private final SignInAuthorizationManagers authorization;

  public PasskeyRegistrationGuard(SignInAuthorizationManagers authorization) {
    this.authorization = authorization;
  }

  @Override
  public Optional<Actor.Setup> requirePermission(UserId owner) {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || !authentication.isAuthenticated()
        || !owner.value().toString().equals(authentication.getName())
        || !authorization.mayAddPasskeyNow(authentication)) {
      throw new IllegalStateException("Not allowed to add a passkey");
    }
    return authentication instanceof SignInSetupAuthenticationToken setup
        ? Optional.of(setup.getPrincipal())
        : Optional.empty();
  }
}
