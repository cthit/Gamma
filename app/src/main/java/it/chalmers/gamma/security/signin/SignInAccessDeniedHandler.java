package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.adapter.primary.rpc.PageRedirectsSupport;
import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcErrors;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfException;

public class SignInAccessDeniedHandler implements AccessDeniedHandler {

  public static final String CSRF_REJECTED_HEADER = "X-Gamma-Csrf-Rejected";

  private final SignInAuthorizationManagers signInAuthorizationManagers;
  private final AccessDeniedHandler forbidden = new AccessDeniedHandlerImpl();

  public SignInAccessDeniedHandler(SignInAuthorizationManagers signInAuthorizationManagers) {
    this.signInAuthorizationManagers = signInAuthorizationManagers;
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      AccessDeniedException accessDeniedException)
      throws IOException, ServletException {
    if (accessDeniedException instanceof CsrfException) {
      if (PageRedirects.isRpc(request)) {
        String page = request.getHeader(PageRedirects.PAGE_HEADER);
        PageRedirects.reloadForNewToken(
            response, PageRedirectsSupport.isSamePath(page) ? page : "/");
        return;
      }
      response.setHeader(CSRF_REJECTED_HEADER, "true");
      this.forbidden.handle(request, response, accessDeniedException);
      return;
    }

    if (PageRedirects.isRpc(request) && AdminOnly.deniedForNotBeingAnAdmin(accessDeniedException)) {
      RpcErrors.write(
          response, RpcCode.PERMISSION_DENIED, "You are not authorized to view this page.");
      return;
    }

    if (SecurityContextHolder.getContext().getAuthentication()
        instanceof SignInSetupAuthenticationToken setup) {
      if (!this.signInAuthorizationManagers.isSetupStillAllowed(setup)) {
        new SecurityContextLogoutHandler()
            .logout(request, response, SecurityContextHolder.getContext().getAuthentication());
        PageRedirects.redirect(request, response, "/login?sign-in-setup-expired");
        return;
      }
      PageRedirects.redirect(request, response, SignInSetupSessions.SETUP_URL);
    } else {
      PageRedirects.redirect(request, response, "/");
    }
  }
}
