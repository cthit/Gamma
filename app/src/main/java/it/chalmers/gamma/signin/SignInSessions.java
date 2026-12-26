package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.SignInSetupAuthentication.Reason;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.stereotype.Component;

/** Changes who the browser of this request is signed in as, and what they have shown. */
@Component
public class SignInSessions {

  /** Where someone chooses how they sign in. */
  public static final String SETUP_PAGE = "/sign-in-setup";

  private final SecurityContextRepository stored = new HttpSessionSecurityContextRepository();

  /** For {@link #renew}. Spring Security also does it when someone signs in. */
  static SessionAuthenticationStrategy renewal() {
    return new CompositeSessionAuthenticationStrategy(
        List.of(
            new ChangeSessionIdAuthenticationStrategy(),
            new CsrfAuthenticationStrategy(new HttpSessionCsrfTokenRepository())));
  }

  /**
   * Gives the session a new id when it can do more than before, in case someone else knew the old
   * one.
   */
  void renew(HttpServletRequest request, HttpServletResponse response) {
    renewal()
        .onAuthentication(
            SecurityContextHolder.getContext().getAuthentication(), request, response);
  }

  /** Does nothing if they are no longer signing in. */
  public void addFactor(
      Factor factor, Instant shownAt, HttpServletRequest request, HttpServletResponse response) {
    var session = SecurityContextHolder.getContext().getAuthentication();
    if (SignInAccess.isPerson(session)) save(factor.addTo(session, shownAt), request, response);
  }

  /** Lets them choose how to sign in, and nothing else. */
  public void startSetup(
      SessionStart start, Reason reason, HttpServletRequest request, HttpServletResponse response) {
    request.getSession(true);
    renew(request, response);
    save(
        new SignInSetupAuthenticationToken(new SignInSetupAuthentication(start, reason)),
        request,
        response);
  }

  public void end(HttpServletRequest request, HttpServletResponse response) {
    new SecurityContextLogoutHandler()
        .logout(request, response, SecurityContextHolder.getContext().getAuthentication());
  }

  private void save(
      Authentication session, HttpServletRequest request, HttpServletResponse response) {
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(session);
    SecurityContextHolder.setContext(context);
    this.stored.saveContext(context, request, response);
  }
}
