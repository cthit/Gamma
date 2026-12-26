package it.chalmers.gamma.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Only starts a session for a token that a page has asked for.
 *
 * <p>A form that is sent without a token is refused. Spring would also store a new token for it,
 * and so start a session for everyone who sends one.
 */
final class PageIssuedCsrfTokenRepository implements CsrfTokenRepository {

  private final CsrfTokenRepository tokens = new HttpSessionCsrfTokenRepository();
  private final RequestMatcher checked;

  PageIssuedCsrfTokenRepository(RequestMatcher checked) {
    this.checked = checked;
  }

  @Override
  public CsrfToken generateToken(HttpServletRequest request) {
    return this.tokens.generateToken(request);
  }

  @Override
  public void saveToken(CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
    if (token != null && this.checked.matches(request)) {
      return;
    }
    this.tokens.saveToken(token, request, response);
  }

  @Override
  public CsrfToken loadToken(HttpServletRequest request) {
    return this.tokens.loadToken(request);
  }
}
