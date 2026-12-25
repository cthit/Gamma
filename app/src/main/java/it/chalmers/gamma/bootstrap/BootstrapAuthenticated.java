package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.access.Caller;
import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Lets Gamma create what is missing when it starts. */
final class BootstrapAuthenticated extends AbstractAuthenticationToken {

  BootstrapAuthenticated() {
    super(List.of());
    setAuthenticated(true);
  }

  @Override
  public Object getCredentials() {
    return null;
  }

  @Override
  public Caller getPrincipal() {
    return new Caller.Gamma();
  }
}
