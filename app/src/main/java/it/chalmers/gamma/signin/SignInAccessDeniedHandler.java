package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.rpc.PageRedirectsSupport;
import it.chalmers.gamma.platform.rpc.RpcCode;
import it.chalmers.gamma.platform.rpc.RpcDispatcher;
import it.chalmers.gamma.platform.rpc.RpcErrors;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.CsrfException;

/** Answers someone who has a session but may not do this, and lacks no step of signing in. */
class SignInAccessDeniedHandler implements AccessDeniedHandler {

  private static final String CSRF_REJECTED_HEADER = "X-Gamma-Csrf-Rejected";

  private final SignInAccess access;
  private final SignInSessions sessions;
  private final AccessDeniedHandler forbidden = new AccessDeniedHandlerImpl();

  SignInAccessDeniedHandler(SignInAccess access, SignInSessions sessions) {
    this.access = access;
    this.sessions = sessions;
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException reason)
      throws IOException, ServletException {
    boolean isCall = RpcDispatcher.isCall(request);
    var session = SecurityContextHolder.getContext().getAuthentication();
    if (reason instanceof CsrfException) {
      rejectToken(request, response, reason);
    } else if (isCall && AdminOnly.deniedForNotBeingAnAdmin(reason)) {
      RpcErrors.write(
          response, RpcCode.PERMISSION_DENIED, "You are not authorized to view this page.");
    } else if (!(session instanceof SignInSetupAuthenticationToken setup)) {
      PageRedirects.redirect(request, response, "/");
    } else if (this.access.isSetupStillAllowed(setup)) {
      PageRedirects.redirect(request, response, SignInSessions.SETUP_PAGE);
    } else {
      this.sessions.end(request, response);
      PageRedirects.redirect(request, response, "/login?sign-in-setup-expired");
    }
  }

  /** The session of the page is over. Its next request gets a token for the new one. */
  private void rejectToken(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException reason)
      throws IOException, ServletException {
    if (RpcDispatcher.isCall(request)) {
      String page = request.getHeader(SavedPages.PAGE_HEADER);
      PageRedirects.reload(response, PageRedirectsSupport.isSamePath(page) ? page : "/");
    } else {
      response.setHeader(CSRF_REJECTED_HEADER, "true");
      this.forbidden.handle(request, response, reason);
    }
  }
}
