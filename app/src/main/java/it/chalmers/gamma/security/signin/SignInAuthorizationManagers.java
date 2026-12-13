package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.SignInRequirements;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.signin.SignInSetup;
import it.chalmers.gamma.app.signin.domain.SignInState;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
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
public class SignInAuthorizationManagers {

  private enum Action {
    SIGN_IN,
    CONFIRM,
    CONFIRM_IF_PASSWORDLESS,
    ADD_PASSKEY
  }

  public record Session(Authentication authentication, UserSignInMethods account) {}

  private record Opened(Authentication session, Optional<UserSignInMethods> account) {}

  private static final String OPENED = Opened.class.getName();

  private static final AuthenticationTrustResolver TRUST_RESOLVER =
      new AuthenticationTrustResolverImpl();

  private final SignInRequirements signInRequirements;
  private final SignInSetup setup;

  public SignInAuthorizationManagers(SignInRequirements signInRequirements, SignInSetup setup) {
    this.signInRequirements = signInRequirements;
    this.setup = setup;
  }

  public <T> AuthorizationManager<T> signedIn() {
    return (authentication, object) -> authorize(authentication, object, Action.SIGN_IN);
  }

  public <T> AuthorizationManager<T> signedInUser() {
    return (authentication, object) -> {
      Authentication current = authentication.get();
      if (current != null && TRUST_RESOLVER.isAuthenticated(current) && !isUserSession(current)) {
        return new AuthorizationDecision(false);
      }
      return authorize(authentication, object, Action.SIGN_IN);
    };
  }

  public <T> AuthorizationManager<T> recentlySignedIn() {
    return (authentication, object) -> authorize(authentication, object, Action.CONFIRM);
  }

  public <T> AuthorizationManager<T> recentlySignedInIfPasswordless() {
    return (authentication, object) ->
        authorize(authentication, object, Action.CONFIRM_IF_PASSWORDLESS);
  }

  public AuthorizationManager<RequestAuthorizationContext> mayAddPasskey() {
    return (authentication, object) -> {
      if (authentication.get() instanceof SignInSetupAuthenticationToken setup) {
        return new AuthorizationDecision(mayAddPasskeyDuringSetup(setup));
      }
      return authorize(authentication, object, Action.ADD_PASSKEY);
    };
  }

  private boolean mayAddPasskeyDuringSetup(SignInSetupAuthenticationToken token) {
    return setup
        .progress(token.getPrincipal())
        .map(progress -> progress.step().canRegisterPasskey())
        .orElse(false);
  }

  public boolean mayAddPasskeyNow(Authentication authentication) {
    AuthorizationResult result = mayAddPasskey().authorize(() -> authentication, null);
    return result != null && result.isGranted();
  }

  public boolean isSetupStillAllowed(SignInSetupAuthenticationToken token) {
    return setup.isAllowed(token.getPrincipal());
  }

  public AuthorizationManager<RequestAuthorizationContext> signingIn() {
    return (authentication, object) ->
        new AuthorizationDecision(isUserSession(authentication.get()));
  }

  public AuthorizationManager<RequestAuthorizationContext> settingUpSignIn() {
    return (authentication, object) ->
        new AuthorizationDecision(
            authentication.get() instanceof SignInSetupAuthenticationToken setup
                && isSetupStillAllowed(setup));
  }

  public AuthorizationManager<RequestAuthorizationContext> signingInWithTotp() {
    return passwordStep(UserSignInMethods::hasTotp);
  }

  public AuthorizationManager<RequestAuthorizationContext> signingInWithEmail() {
    return passwordStep(SignInAuthorizationManagers::needsEmailCode);
  }

  private AuthorizationManager<RequestAuthorizationContext> passwordStep(
      Predicate<UserSignInMethods> allowed) {
    return (authentication, object) -> {
      var current = authentication.get();
      return new AuthorizationDecision(
          isUserSession(current)
              && SignInFactors.has(current, SignInFactors.PASSWORD)
              && active(current, object).filter(allowed).isPresent());
    };
  }

  public Optional<Session> open(Authentication stored, HttpServletRequest request) {
    var account = active(stored);
    var session = SignInFactors.inItsGeneration(stored);
    request.setAttribute(OPENED, new Opened(session, account));
    return account.map(user -> new Session(session, user));
  }

  private Optional<UserSignInMethods> active(Authentication current, @Nullable Object subject) {
    var request =
        switch (subject) {
          case RequestAuthorizationContext context -> context.getRequest();
          case HttpServletRequest direct -> direct;
          case null, default -> null;
        };
    return request != null
            && request.getAttribute(OPENED) instanceof Opened opened
            && opened.session() == current
        ? opened.account()
        : active(current);
  }

  private Optional<UserSignInMethods> active(Authentication current) {
    return signInRequirements
        .of(current.getName())
        .filter(user -> !user.locked() && !SignInFactors.isRevoked(current, user.sessions()));
  }

  public static boolean needsEmailCode(UserSignInMethods user) {
    return user.requirement(false) == SignInState.Requirement.PASSWORD_AND_EMAIL;
  }

  private <T> @Nullable AuthorizationResult authorize(
      Supplier<? extends @Nullable Authentication> authentication, T object, Action action) {
    Authentication current = authentication.get();
    if (current == null || !TRUST_RESOLVER.isAuthenticated(current)) {
      return new AuthorizationDecision(false);
    }

    if (current instanceof SignInSetupAuthenticationToken) {
      return new AuthorizationDecision(false);
    }

    if (!isUserSession(current)) {
      return new AuthorizationDecision(true);
    }

    var methods = active(current, object);
    if (methods.isEmpty()) return new AuthorizationDecision(false);
    var user = methods.orElseThrow();
    boolean confirm =
        switch (action) {
          case SIGN_IN -> false;
          case CONFIRM, ADD_PASSKEY -> true;
          case CONFIRM_IF_PASSWORDLESS -> !user.hasPassword();
        };
    return factors(
            user,
            current,
            confirm ? SignInFactors.CONFIRMATION_VALIDITY : null,
            action == Action.ADD_PASSKEY)
        .authorize(authentication, object);
  }

  private static <T> AuthorizationManager<T> factors(
      UserSignInMethods user,
      Authentication current,
      @Nullable Duration validity,
      boolean addingPasskey) {
    AllRequiredFactorsAuthorizationManager<T> passkey = require(validity, SignInFactors.PASSKEY);

    var requirement = user.requirement(addingPasskey);
    AllRequiredFactorsAuthorizationManager<T> password =
        switch (requirement) {
          case PASSKEY -> passkey;
          case PASSWORD_AND_TOTP -> require(validity, SignInFactors.PASSWORD, SignInFactors.TOTP);
          case PASSWORD_AND_EMAIL -> require(validity, SignInFactors.PASSWORD, SignInFactors.EMAIL);
          case ADMIN_ENROLLMENT -> require(validity, SignInFactors.PASSWORD);
        };
    if (requirement == SignInState.Requirement.PASSKEY) return passkey;

    List<AllRequiredFactorsAuthorizationManager<T>> options = new ArrayList<>();
    boolean passwordFirst =
        SignInFactors.has(current, SignInFactors.PASSWORD)
            || (!SignInFactors.has(current, SignInFactors.PASSKEY) && !user.hasPasskey());
    if (!passwordFirst) {
      options.add(passkey);
    }
    options.add(password);
    if (needsEmailCode(user) && SignInFactors.has(current, SignInFactors.TOTP)) {
      options.add(require(validity, SignInFactors.PASSWORD, SignInFactors.TOTP));
    }
    if (passwordFirst) {
      options.add(passkey);
    }
    return anyOf(options);
  }

  @SuppressWarnings("unchecked")
  private static <T> AuthorizationManager<T> anyOf(
      List<AllRequiredFactorsAuthorizationManager<T>> options) {
    return AllRequiredFactorsAuthorizationManager.anyOf(
        options.toArray(AllRequiredFactorsAuthorizationManager[]::new));
  }

  private static <T> AllRequiredFactorsAuthorizationManager<T> require(
      @Nullable Duration validity, String... factors) {
    AllRequiredFactorsAuthorizationManager.Builder<T> builder =
        AllRequiredFactorsAuthorizationManager.builder();
    for (String factor : factors) {
      builder.requireFactor(required -> {
        required.authority(factor);
        if (validity != null) {
          required.validDuration(validity);
        }
      });
    }
    return builder.build();
  }

  public static boolean isUserSession(@Nullable Authentication authentication) {
    return authentication != null
        && authentication.isAuthenticated()
        && (authentication instanceof UsernamePasswordAuthenticationToken
            || authentication instanceof WebAuthnAuthentication);
  }
}
