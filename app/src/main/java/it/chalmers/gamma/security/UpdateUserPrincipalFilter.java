package it.chalmers.gamma.security;

import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.security.authentication.SigningInAuthentication;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.SignInSetupAuthenticationToken;
import it.chalmers.gamma.security.signin.SignInSetupSessions;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

public class UpdateUserPrincipalFilter implements Filter {

  private static final String SETUP_RPC = RpcDispatcher.PATH + "gamma.web.v1.SignInSetupService/";

  private final TrustedUserDetailsRepository userDetailsRepository;
  private final AdminRepository adminRepository;
  private final SignInAuthorizationManagers signInAuthorizationManagers;

  public UpdateUserPrincipalFilter(
      TrustedUserDetailsRepository userDetailsRepository,
      AdminRepository adminRepository,
      SignInAuthorizationManagers signInAuthorizationManagers) {
    this.userDetailsRepository = userDetailsRepository;
    this.adminRepository = adminRepository;
    this.signInAuthorizationManagers = signInAuthorizationManagers;
  }

  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (SignInAuthorizationManagers.isUserSession(authentication)) {
      try {
        final GammaUser gammaUser =
            userDetailsRepository.getGammaUser(
                UUID.fromString(authentication.getName()), authentication);
        var token = (AbstractAuthenticationToken) SignInFactors.inItsGeneration(authentication);
        SecurityContextHolder.getContext().setAuthentication(token);

        if (isSignedIn(token, request)) {
          token.setDetails(
              new UserAuthentication(gammaUser, adminRepository.isAdmin(gammaUser.id())));
        } else {
          token.setDetails(new SigningInAuthentication(gammaUser));
        }
      } catch (UsernameNotFoundException | IllegalArgumentException ignored) {
        clearSession(request);
      }
    } else if (authentication instanceof SignInSetupAuthenticationToken setup
        && !this.signInAuthorizationManagers.isSetupStillAllowed(setup)
        && !isSetupRequest(request)) {
      clearSession(request);
    }

    chain.doFilter(request, response);
  }

  private boolean isSignedIn(Authentication authentication, ServletRequest request) {
    AuthorizationResult result =
        this.signInAuthorizationManagers.signedIn().authorize(() -> authentication, request);
    return result != null && result.isGranted();
  }

  private static boolean isSetupRequest(ServletRequest request) {
    if (!(request instanceof HttpServletRequest httpServletRequest)) {
      return false;
    }
    String path = httpServletRequest.getServletPath();
    return path.equals(SignInSetupSessions.SETUP_URL)
        || path.startsWith(SignInSetupSessions.SETUP_URL + "/")
        || path.startsWith(SETUP_RPC)
        || path.equals("/webauthn/register")
        || path.startsWith("/webauthn/register/");
  }

  private static void clearSession(ServletRequest request) {
    SecurityContextHolder.getContext().setAuthentication(null);

    if (request instanceof HttpServletRequest httpServletRequest) {
      HttpSession session = httpServletRequest.getSession(false);
      if (session != null) {
        try {
          session.invalidate();
        } catch (IllegalStateException alreadyInvalidated) {
        }
      }
    }
  }
}
