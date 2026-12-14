package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.security.authentication.UserAuthentication;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;

public final class AdminOnly {

  private AdminOnly() {}

  public static <T> AuthorizationManager<T> of(AuthorizationManager<T> signIn) {
    return (authentication, object) -> {
      AuthorizationResult result = signIn.authorize(authentication, object);
      if (result != null && !result.isGranted()) {
        return result;
      }
      return isAdmin(authentication.get()) ? new AuthorizationDecision(true) : new NotAdmin();
    };
  }

  static boolean isAdmin(@Nullable Authentication authentication) {
    if (authentication == null) {
      return false;
    }
    if (authentication.getPrincipal() instanceof UserAuthentication user) {
      return user.isAdmin();
    }
    return authentication.getDetails() instanceof UserAuthentication user && user.isAdmin();
  }

  public static boolean deniedForNotBeingAnAdmin(Exception exception) {
    return exception instanceof AuthorizationDeniedException denied
        && denied.getAuthorizationResult() instanceof NotAdmin;
  }

  public static final class NotAdmin extends AuthorizationDecision {

    NotAdmin() {
      super(false);
    }
  }
}
