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

class LoginThrottlingFilter extends OncePerRequestFilter {

  private static final int PER_DAY = 50;
  private static final String UNCOUNT = LoginThrottlingFilter.class.getName() + ".UNCOUNT";

  private final DailyCounters counters;

  LoginThrottlingFilter(DailyCounters counters) {
    this.counters = counters;
  }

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
