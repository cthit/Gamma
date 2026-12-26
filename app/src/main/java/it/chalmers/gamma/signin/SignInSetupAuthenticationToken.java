package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SignInSetupAuthentication;
import java.io.Serial;
import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;

/** The session of someone who is choosing how to sign in, as Spring Security wants to have it. */
final class SignInSetupAuthenticationToken extends AbstractAuthenticationToken {

  @Serial private static final long serialVersionUID = 1L;

  private final SignInSetupAuthentication setup;

  SignInSetupAuthenticationToken(SignInSetupAuthentication setup) {
    super(List.of());
    this.setup = setup;
    super.setAuthenticated(true);
  }

  @Override
  public Object getCredentials() {
    return "";
  }

  @Override
  public SignInSetupAuthentication getPrincipal() {
    return this.setup;
  }

  /** The id of the account, like that of any other session. */
  @Override
  public String getName() {
    return this.setup.userId().toString();
  }

  @Override
  public void setAuthenticated(boolean authenticated) {
    if (authenticated) throw new IllegalArgumentException("Can't be set to trusted");
    super.setAuthenticated(false);
  }
}
