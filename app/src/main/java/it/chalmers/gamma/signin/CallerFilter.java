package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.platform.rpc.RpcDispatcher;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Settles who the {@link Caller} is, once for the request, and ends sessions that are over.
 *
 * <p>The session itself only says which account it belongs to and what was shown.
 */
public class CallerFilter extends OncePerRequestFilter {

  private static final String SETUP_RPC = RpcDispatcher.PATH + "gamma.web.v1.SignInSetupService/";

  private final SignInAccess access;

  public CallerFilter(SignInAccess access) {
    this.access = access;
  }

  /** The error page is shown to the same caller, in a second pass through the filters. */
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  @Override
  protected boolean shouldNotFilterAsyncDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var stored = SecurityContextHolder.getContext().getAuthentication();
    if (SignInAccess.isPerson(stored)) {
      this.access
          .open(stored, request)
          .ifPresentOrElse(opened -> identify(opened, request), () -> endSession(request));
    } else if (stored instanceof SignInSetupAuthenticationToken setup
        && !isAboutSetup(request)
        && !this.access.isSetupStillAllowed(setup)) {
      endSession(request);
    }
    chain.doFilter(request, response);
  }

  private void identify(SignInAccess.Opened opened, HttpServletRequest request) {
    var session = (AbstractAuthenticationToken) opened.session();
    var account = opened.methods();
    SecurityContextHolder.getContext().setAuthentication(session);
    session.setDetails(
        isSignedIn(session, request)
            ? new Caller.Member(account.user(), account.admin())
            : new Caller.SigningIn(account.user()));
  }

  private boolean isSignedIn(Authentication session, HttpServletRequest request) {
    var result = this.access.signedIn().authorize(() -> session, request);
    return result != null && result.isGranted();
  }

  /** These tell people that their setup has expired, which takes the session. */
  private static boolean isAboutSetup(HttpServletRequest request) {
    String path = request.getServletPath();
    return path.equals(SignInSessions.SETUP_PAGE)
        || path.startsWith(SignInSessions.SETUP_PAGE + "/")
        || path.startsWith(SETUP_RPC)
        || path.equals("/webauthn/register")
        || path.startsWith("/webauthn/register/");
  }

  private static void endSession(HttpServletRequest request) {
    SecurityContextHolder.getContext().setAuthentication(null);
    var session = request.getSession(false);
    if (session == null) return;
    try {
      session.invalidate();
    } catch (IllegalStateException alreadyEnded) {
      // By another request of the same browser.
    }
  }
}
