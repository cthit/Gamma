package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.DailyCounters;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits how often one address can try to sign in during a day.
 *
 * <p>All steps count, right or wrong, but the code that finishes a sign-in is taken back. A sign-in
 * with a password and a code then counts once.
 */
class LoginThrottlingFilter extends OncePerRequestFilter {

  private static final int PER_DAY = 50;
  private static final String UNCOUNT = LoginThrottlingFilter.class.getName() + ".UNCOUNT";

  private final DailyCounters counters;

  LoginThrottlingFilter(DailyCounters counters) {
    this.counters = counters;
  }

  /** Does not count this request. */
  static void uncount(HttpServletRequest request) {
    request.setAttribute(UNCOUNT, true);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String throttledPage = throttledPage(request);
    if (throttledPage == null) {
      chain.doFilter(request, response);
      return;
    }
    String counter = "login:" + request.getRemoteAddr();
    if (!this.counters.countUpTo(PER_DAY, counter)) {
      response.sendRedirect(throttledPage);
      return;
    }
    chain.doFilter(request, response);
    if (request.getAttribute(UNCOUNT) != null) this.counters.uncount(counter);
  }

  /** The page that says that it was too often. Null if this is not a step of signing in. */
  private static @Nullable String throttledPage(HttpServletRequest request) {
    if (!"POST".equals(request.getMethod())) return null;
    boolean isConfirming =
        SignInAccess.isPerson(SecurityContextHolder.getContext().getAuthentication());
    String step = request.getServletPath();
    return switch (step) {
      case SignInPages.LOGIN ->
          isConfirming || request.getParameter(SignInPages.CONFIRMING) != null
              ? SignInPages.CONFIRM + "?throttle"
              : SignInPages.LOGIN + "?throttle=true";
      case "/login/webauthn" ->
          isConfirming ? SignInPages.CONFIRM + "?throttle" : SignInPages.LOGIN + "?throttle=true";
      case SignInPages.TOTP, SignInPages.EMAIL, SignInPages.RECOVERY -> step + "?throttle";
      default -> null;
    };
  }
}
