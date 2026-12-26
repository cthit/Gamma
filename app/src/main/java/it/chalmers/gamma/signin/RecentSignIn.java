package it.chalmers.gamma.signin;

import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class RecentSignIn {

  private final SignInAccess access;

  RecentSignIn(SignInAccess access) {
    this.access = access;
  }

  public boolean isCurrent() {
    return isGranted(this.access.signedInPerson());
  }

  public boolean isRecent() {
    return isGranted(this.access.recentlySignedIn());
  }

  private static boolean isGranted(AuthorizationManager<Object> rule) {
    var session = SecurityContextHolder.getContext().getAuthentication();
    AuthorizationResult result = rule.authorize(() -> session, null);
    return result != null && result.isGranted();
  }
}
