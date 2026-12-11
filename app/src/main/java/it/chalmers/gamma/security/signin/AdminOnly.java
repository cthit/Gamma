package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.security.authentication.UserAuthentication;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;

/**
 * Urls that only admins may use, on top of the sign-in they need. The facades check that the user
 * is an admin as well; this stops everyone else at the door.
 *
 * <p>A user who still has a sign-in step to take is sent to it first. A signed in user who is not
 * an admin is denied with {@link NotAdmin}, which {@link SignInAccessDeniedHandler} answers with
 * {@code permission_denied} for calls of the web interface, so that it shows "unauthorized".
 */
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

  /**
   * Whether the user is an admin, as {@code UpdateUserPrincipalFilter} found out from the database
   * for this request.
   */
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

  /** Signed in, but not as an admin. */
  public static final class NotAdmin extends AuthorizationDecision {

    NotAdmin() {
      super(false);
    }
  }
}
