package it.chalmers.gamma.signin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Only lets those who may add a passkey start to do so.
 *
 * <p>Spring Security answers {@code POST /webauthn/register/options} in a filter that runs before
 * the rules for each URL are checked, so they can't say it.
 */
class PasskeyOptionsAccessFilter extends OncePerRequestFilter {

  private static final AuthenticationTrustResolver TRUST = new AuthenticationTrustResolverImpl();

  private final SignInAccess access;

  PasskeyOptionsAccessFilter(SignInAccess access) {
    this.access = access;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getMethod().equals("POST")
        || !request.getServletPath().equals("/webauthn/register/options");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var session = SecurityContextHolder.getContext().getAuthentication();
    if (TRUST.isAuthenticated(session)) {
      var result = this.access.mayAddPasskey().authorize(() -> session, request);
      if (result == null) result = new AuthorizationDecision(false);
      if (!result.isGranted()) throw new AuthorizationDeniedException("Access Denied", result);
    }
    chain.doFilter(request, response);
  }
}
