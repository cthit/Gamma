package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import java.io.Serial;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AbstractAuthenticationToken;

public final class EmailCodeAuthenticationRequestToken extends AbstractAuthenticationToken {

  @Serial private static final long serialVersionUID = 1L;

  private final String name;
  private final String code;
  private final @Nullable SentCode sent;

  /**
   * @param sent the code that was mailed in this session, or null if none was
   */
  public EmailCodeAuthenticationRequestToken(String name, String code, @Nullable SentCode sent) {
    super(List.of());
    this.name = name;
    this.code = code;
    this.sent = sent;
    super.setAuthenticated(false);
  }

  @Override
  public String getCredentials() {
    return this.code;
  }

  @Override
  public String getPrincipal() {
    return this.name;
  }

  @Override
  public String getName() {
    return this.name;
  }

  public @Nullable SentCode sent() {
    return this.sent;
  }

  @Override
  public void setAuthenticated(boolean authenticated) {
    if (authenticated) {
      throw new IllegalArgumentException("Can't be set to trusted");
    }
    super.setAuthenticated(false);
  }
}
