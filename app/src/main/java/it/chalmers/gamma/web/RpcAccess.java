package it.chalmers.gamma.web;

import it.chalmers.gamma.platform.rpc.RpcDispatcher;
import it.chalmers.gamma.platform.rpc.RpcMethods;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.signin.AdminOnly;
import it.chalmers.gamma.signin.SignInAuthorizationManagers;
import java.util.Optional;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.SingleResultAuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/**
 * Checks each call from the web against the {@code @Allow} of its method.
 *
 * <p>This happens before the call is read, so that a caller who lacks a step of signing in is sent
 * to that step. A method that does not exist is only revealed to those who are signed in.
 */
@Component
class RpcAccess implements AuthorizationManager<RequestAuthorizationContext> {

  private final RpcMethods methods;
  private final SignInAuthorizationManagers signIn;

  RpcAccess(RpcMethods methods, SignInAuthorizationManagers signIn) {
    this.methods = methods;
    this.signIn = signIn;
  }

  @Override
  public @Nullable AuthorizationResult authorize(
      Supplier<? extends @Nullable Authentication> authentication,
      RequestAuthorizationContext context) {
    var request = context.getRequest();
    boolean call = RpcDispatcher.isCall(request) && HttpMethod.POST.matches(request.getMethod());
    Who who =
        Optional.ofNullable(call ? RpcDispatcher.pathOf(request) : null)
            .map(path -> path.substring(RpcDispatcher.PATH.length()))
            .flatMap(this.methods::whoMayCall)
            .orElse(Who.MEMBER);
    return check(who).authorize(authentication, context);
  }

  private AuthorizationManager<RequestAuthorizationContext> check(Who who) {
    return switch (who) {
      case ANYONE -> SingleResultAuthorizationManager.permitAll();
      case SIGNED_OUT -> AuthenticatedAuthorizationManager.anonymous();
      case SIGNING_IN -> this.signIn.signingIn();
      case SIGNING_IN_WITH_EMAIL -> this.signIn.signingInWithEmail();
      case SETTING_UP_SIGN_IN -> this.signIn.settingUpSignIn();
      case MEMBER -> this.signIn.signedIn();
      case RECENT_MEMBER -> this.signIn.recentlySignedIn();
      case RECENT_MEMBER_IF_PASSWORDLESS -> this.signIn.recentlySignedInIfPasswordless();
      case ADMIN -> AdminOnly.of(this.signIn.signedIn());
      case RECENT_ADMIN -> AdminOnly.of(this.signIn.recentlySignedIn());
    };
  }
}
