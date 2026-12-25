package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.signin.SignInAuthorizationManagers;
import it.chalmers.gamma.signin.SignInSetupAuthenticationToken;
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
  public Optional<SignInSetupAuthentication> requirePermission(UserId owner) {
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
