package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.Caller;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationManager;

/**
 * Administrators who have signed in as far as the given rule asks for.
 *
 * <p>Others are refused in another way than for a missing step, since signing in again would not
 * help them.
 */
public final class AdminOnly {

  private static final class NotAdmin extends AuthorizationDecision {
    private NotAdmin() {
      super(false);
    }
  }

  private AdminOnly() {}

  public static <T> AuthorizationManager<T> of(AuthorizationManager<T> signedIn) {
    return (session, subject) -> {
      var result = signedIn.authorize(session, subject);
      if (result != null && !result.isGranted()) return result;
      return Caller.of(session.get()) instanceof Caller.Member member && member.isAdmin()
          ? new AuthorizationDecision(true)
          : new NotAdmin();
    };
  }

  static boolean deniedForNotBeingAnAdmin(Exception reason) {
    return reason instanceof AuthorizationDeniedException denied
        && denied.getAuthorizationResult() instanceof NotAdmin;
  }
}
