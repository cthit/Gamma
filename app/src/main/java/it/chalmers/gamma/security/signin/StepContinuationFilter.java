package it.chalmers.gamma.security.signin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Follows the continuation of a sign-in step's location as the browser loads it, before anything
 * decides whether the step may be shown: the page that the call which asked for the step was made
 * from becomes the request to return to (see {@link PageRedirects#followContinuation}).
 */
public class StepContinuationFilter extends OncePerRequestFilter {

  private final RequestCache requestCache;

  public StepContinuationFilter(RequestCache requestCache) {
    this.requestCache = requestCache;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (!PageRedirects.followContinuation(request, response, this.requestCache)) {
      chain.doFilter(request, response);
    }
  }
}
