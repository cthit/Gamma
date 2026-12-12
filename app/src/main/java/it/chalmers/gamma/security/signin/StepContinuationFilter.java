package it.chalmers.gamma.security.signin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.web.filter.OncePerRequestFilter;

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
