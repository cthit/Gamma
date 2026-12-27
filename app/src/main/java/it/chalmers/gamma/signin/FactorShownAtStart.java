package it.chalmers.gamma.signin;

import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;

class FactorShownAtStart implements AuthenticationProvider {

  private final Factor factor;
  private final AuthenticationProvider check;

  FactorShownAtStart(Factor factor, AuthenticationProvider check) {
    this.factor = factor;
    this.check = check;
  }

  @Override
  public @Nullable Authentication authenticate(Authentication attempt)
      throws AuthenticationException {
    var start = Instant.now();
    var session = this.check.authenticate(attempt);
    return session == null ? null : this.factor.addTo(session, start);
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return this.check.supports(authentication);
  }
}
