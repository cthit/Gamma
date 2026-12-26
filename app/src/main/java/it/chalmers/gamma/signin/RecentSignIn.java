package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.Refusal;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class RecentSignIn {

  private final SignInAccess access;
  private final People people;

  RecentSignIn(SignInAccess access, People people) {
    this.access = access;
    this.people = people;
  }

  public UserId lockAndRequireCurrent() {
    return lockAndCheck(this.access.signedInPerson());
  }

  public UserId lockAndRequireRecent() {
    return lockAndCheck(this.access.recentlySignedIn());
  }

  private UserId lockAndCheck(AuthorizationManager<Object> rule) {
    var me = Caller.me();
    this.people.lockExisting(me);
    if (!isGranted(rule)) throw Refusal.denied();
    return me;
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
