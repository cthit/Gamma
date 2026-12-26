package it.chalmers.gamma.signin;

import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;

/**
 * Says that a factor was shown when the check of it began, not when it ended.
 *
 * <p>If the sessions of the account are revoked during the check, this one is then older than that,
 * and revoked too.
 */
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
