package it.chalmers.gamma.signin;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AllRequiredFactorsAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthentication;
import org.springframework.stereotype.Component;

@Component
public class SignInAccess {

  private static final AuthenticationTrustResolver TRUST = new AuthenticationTrustResolverImpl();

  private final Credentials credentials;
  private final SignInSetup setup;

  SignInAccess(Credentials credentials, SignInSetup setup) {
    this.credentials = credentials;
    this.setup = setup;
  }

  public static boolean isPerson(@Nullable Authentication session) {
    return session != null
        && session.isAuthenticated()
        && (session instanceof UsernamePasswordAuthenticationToken
            || session instanceof WebAuthnAuthentication);
  }

  public <T> AuthorizationManager<T> signedIn() {
    return (session, subject) -> check(session.get(), subject, false, methods -> false);
  }

  public <T> AuthorizationManager<T> signedInPerson() {
    return (session, subject) -> {
      var current = session.get();
      if (current != null && TRUST.isAuthenticated(current) && !isPerson(current)) return no();
      return check(current, subject, false, methods -> false);
    };
  }

  public boolean isSignedInPerson(Authentication session) {
    var result = signedInPerson().authorize(() -> session, null);
    return result != null && result.isGranted();
  }

  public <T> AuthorizationManager<T> recentlySignedIn() {
    return (session, subject) -> check(session.get(), subject, false, methods -> true);
  }

  public <T> AuthorizationManager<T> recentlySignedInIfPasswordless() {
    return (session, subject) ->
        check(session.get(), subject, false, methods -> !methods.hasPassword());
  }

  public <T> AuthorizationManager<T> mayAddPasskey() {
    return (session, subject) ->
        session.get() instanceof SignInSetupAuthenticationToken token
            ? decision(
                this.setup
                    .progress(token.getPrincipal())
                    .filter(SignInSetup.Progress::mayAddPasskeyNow)
                    .isPresent())
            : check(session.get(), subject, true, methods -> true);
  }

  public <T> AuthorizationManager<T> signingIn() {
    return (session, subject) -> decision(isPerson(session.get()));
  }

  public <T> AuthorizationManager<T> signingInWithTotp() {
    return (session, subject) -> hasPasswordAnd(session.get(), subject, SignInMethods::hasTotp);
  }

  public <T> AuthorizationManager<T> signingInWithEmail() {
    return (session, subject) ->
        hasPasswordAnd(session.get(), subject, SignInMethods::needsEmailCode);
  }

  public <T> AuthorizationManager<T> settingUpSignIn() {
    return (session, subject) ->
        decision(
            session.get() instanceof SignInSetupAuthenticationToken token
                && isSetupStillAllowed(token));
  }

  boolean isSetupStillAllowed(SignInSetupAuthenticationToken token) {
    return this.setup.isAllowed(token.getPrincipal());
  }

  private AuthorizationResult hasPasswordAnd(
      @Nullable Authentication session, @Nullable Object subject, Predicate<SignInMethods> may) {
    return decision(
        isPerson(session)
            && Factor.PASSWORD.isShownIn(session)
            && methodsForRequest(session, subject).filter(may).isPresent());
  }

  private AuthorizationResult check(
      @Nullable Authentication session,
      @Nullable Object subject,
      boolean addingPasskey,
      Predicate<SignInMethods> mustBeRecent) {
    if (session == null || !TRUST.isAuthenticated(session)) return no();
    if (session instanceof SignInSetupAuthenticationToken) return no();
    if (!isPerson(session)) return new AuthorizationDecision(true);
    var methods = methodsForRequest(session, subject);
    if (methods.isEmpty()) return no();
    return AllRequiredFactorsAuthorizationManager.anyOf(
            options(session, methods.get(), addingPasskey, mustBeRecent.test(methods.get())))
        .authorize(() -> session, subject);
  }

  @SuppressWarnings("unchecked")
  private static AllRequiredFactorsAuthorizationManager<Object>[] options(
      Authentication session, SignInMethods methods, boolean addingPasskey, boolean recent) {
    return methods.factorsInPromptOrder(addingPasskey, Factor.shownIn(session)).stream()
        .map(factors -> require(factors, recent ? Factor.RECENT : null))
        .toArray(AllRequiredFactorsAuthorizationManager[]::new);
  }

  private static AllRequiredFactorsAuthorizationManager<Object> require(
      List<Factor> factors, @Nullable Duration noOlderThan) {
    var all = AllRequiredFactorsAuthorizationManager.<Object>builder();
    for (var factor : factors) {
      all.requireFactor(required -> {
        required.authority(factor.authority());
        if (noOlderThan != null) required.validDuration(noOlderThan);
      });
    }
    return all.build();
  }

  private static AuthorizationDecision no() {
    return new AuthorizationDecision(false);
  }

  private static AuthorizationDecision decision(boolean granted) {
    return new AuthorizationDecision(granted);
  }

  record Opened(Authentication session, SignInMethods methods) {
    private static final String ATTRIBUTE = Opened.class.getName();
  }

  Optional<Opened> open(Authentication stored, HttpServletRequest request) {
    var opened =
        loadActiveMethods(stored)
            .map(methods -> new Opened(SessionGeneration.withGeneration(stored), methods));
    request.setAttribute(Opened.ATTRIBUTE, opened.orElse(null));
    return opened;
  }

  private Optional<SignInMethods> methodsForRequest(
      Authentication session, @Nullable Object subject) {
    var request =
        switch (subject) {
          case RequestAuthorizationContext context -> context.getRequest();
          case HttpServletRequest direct -> direct;
          case null, default -> null;
        };
    return request != null
            && request.getAttribute(Opened.ATTRIBUTE) instanceof Opened opened
            && opened.session() == session
        ? Optional.of(opened.methods())
        : loadActiveMethods(session);
  }

  private Optional<SignInMethods> loadActiveMethods(Authentication session) {
    return this.credentials
        .methods(session.getName())
        .filter(account ->
            !account.locked() && !SessionGeneration.isRevoked(session, account.sessions()));
  }
}
