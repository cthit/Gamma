package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.SignInSetupCompletion;
import it.chalmers.gamma.app.signin.SignInSetupRecoveryKey;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.signin.SignInRequirements.UserSignInMethods;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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

  private static final AuthenticationTrustResolver TRUST_RESOLVER =
      new AuthenticationTrustResolverImpl();

  private final SignInRequirements signInRequirements;
  private final SignInSetupRecoveryKey setupRecoveryKey;
  private final SignInSetupCompletion setupCompletion;

  public SignInAuthorizationManagers(
      SignInRequirements signInRequirements,
      SignInSetupRecoveryKey setupRecoveryKey,
      SignInSetupCompletion setupCompletion) {
    this.signInRequirements = signInRequirements;
    this.setupRecoveryKey = setupRecoveryKey;
    this.setupCompletion = setupCompletion;
  }

  public <T> AuthorizationManager<T> signedIn() {
    return (authentication, object) -> authorize(authentication, object, null, false);
  }

  public <T> AuthorizationManager<T> signedInUser() {
    return (authentication, object) -> {
      Authentication current = authentication.get();
      if (current != null && TRUST_RESOLVER.isAuthenticated(current) && !isUserSession(current)) {
        return new AuthorizationDecision(false);
      }
      return authorize(authentication, object, null, false);
    };
  }

  public <T> AuthorizationManager<T> recentlySignedIn() {
    return (authentication, object) ->
        authorize(authentication, object, SignInFactors.CONFIRMATION_VALIDITY, false);
  }

  public <T> AuthorizationManager<T> recentlySignedInIfPasswordless() {
    return (authentication, object) -> {
      Authentication current = authentication.get();
      boolean passwordless =
          isUserSession(current)
              && this.signInRequirements
                  .of(current.getName())
                  .map(user -> !user.hasPassword())
                  .orElse(false);
      return authorize(
          authentication, object, passwordless ? SignInFactors.CONFIRMATION_VALIDITY : null, false);
    };
  }

  public AuthorizationManager<RequestAuthorizationContext> mayAddPasskey() {
    return (authentication, object) -> {
      if (authentication.get() instanceof SignInSetupAuthenticationToken setup) {
        return new AuthorizationDecision(mayAddPasskeyDuringSetup(setup));
      }
      return authorize(authentication, object, null, true);
    };
  }

  private boolean mayAddPasskeyDuringSetup(SignInSetupAuthenticationToken setup) {
    if (!isSetupStillAllowed(setup)) return false;
    var principal = setup.getPrincipal();
    boolean done = this.setupCompletion.isDone(principal);
    boolean needsKey = !done && this.setupRecoveryKey.isNeeded(principal);
    boolean passwordOnly =
        !done
            && !needsKey
            && principal.reason() == SignInSetupAuthentication.Reason.EMAIL
            && this.signInRequirements
                .of(setup.getName())
                .map(UserSignInMethods::hasTotp)
                .orElse(true);
    return SignInState.Setup.resume(done, needsKey, passwordOnly).registerPasskey().isPresent();
  }

  public boolean mayAddPasskeyNow(Authentication authentication) {
    AuthorizationResult result = mayAddPasskey().authorize(() -> authentication, null);
    return result != null && result.isGranted();
  }

  public boolean isSetupStillAllowed(SignInSetupAuthenticationToken setup) {
    if (setup.getPrincipal().isExpired()) {
      return false;
    }

    Optional<UserSignInMethods> methods = this.signInRequirements.of(setup.getName());
    if (methods.isEmpty() || methods.get().admin() || methods.get().locked()) {
      return false;
    }

    Instant revokedAt = methods.get().sessionsRevokedAt();
    if (revokedAt != null && !setup.getPrincipal().startedAt().isAfter(revokedAt)) {
      return false;
    }

    return setup.getPrincipal().reason() != SignInSetupAuthentication.Reason.EMAIL
        || methods.get().emailRecovery();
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
    return (authentication, object) -> {
      Authentication current = authentication.get();
      if (!isUserSession(current)) {
        return new AuthorizationDecision(false);
      }

      boolean hasPassword = hasFactor(current, SignInFactors.PASSWORD);
      boolean hasTotp =
          this.signInRequirements
              .of(current.getName())
              .map(UserSignInMethods::hasTotp)
              .orElse(false);
      return new AuthorizationDecision(hasPassword && hasTotp);
    };
  }

  /**
   * The code step for accounts that sign in with a password and have no authenticator app. Admins
   * sign in with passkeys, and an admin adding a first passkey only confirms the password.
   */
  public AuthorizationManager<RequestAuthorizationContext> signingInWithEmail() {
    return (authentication, object) -> {
      Authentication current = authentication.get();
      if (!isUserSession(current) || !hasFactor(current, SignInFactors.PASSWORD)) {
        return new AuthorizationDecision(false);
      }

      return new AuthorizationDecision(
          this.signInRequirements
              .of(current.getName())
              .map(user ->
                  needsEmailCode(user)
                      && !user.locked()
                      && !SignInFactors.isRevoked(current, user.sessionsRevokedAt()))
              .orElse(false));
    };
  }

  public static boolean needsEmailCode(UserSignInMethods user) {
    return requirement(user, false) == SignInState.Requirement.PASSWORD_AND_EMAIL;
  }

  private static SignInState.Requirement requirement(
      UserSignInMethods user, boolean enrollingFirstPasskey) {
    return SignInState.Requirement.forSession(
        user.admin(), user.hasPassword(), user.hasTotp(), enrollingFirstPasskey);
  }

  private <T> @Nullable AuthorizationResult authorize(
      Supplier<? extends @Nullable Authentication> authentication,
      T object,
      @Nullable Duration validity,
      boolean addingPasskey) {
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

    Optional<UserSignInMethods> methods = this.signInRequirements.of(current.getName());
    if (methods.isEmpty()) {
      return new AuthorizationDecision(false);
    }

    UserSignInMethods user = methods.get();
    if (user.locked() || SignInFactors.isRevoked(current, user.sessionsRevokedAt())) {
      return new AuthorizationDecision(false);
    }

    boolean adminSettingUpPasskey = addingPasskey && user.admin() && !user.hasPasskey();
    Duration requiredValidity = addingPasskey ? SignInFactors.CONFIRMATION_VALIDITY : validity;

    return factors(user, current, requiredValidity, adminSettingUpPasskey)
        .authorize(authentication, object);
  }

  private static <T> AuthorizationManager<T> factors(
      UserSignInMethods user,
      Authentication current,
      @Nullable Duration validity,
      boolean signInLikeNonAdmin) {
    AllRequiredFactorsAuthorizationManager<T> passkey = require(validity, SignInFactors.PASSKEY);

    var requirement = requirement(user, signInLikeNonAdmin);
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
        hasFactor(current, SignInFactors.PASSWORD)
            || (!hasFactor(current, SignInFactors.PASSKEY) && !user.hasPasskey());
    if (!passwordFirst) {
      options.add(passkey);
    }
    options.add(password);
    // A session that signed in with an authenticator app that was removed since doesn't need to
    // give an email code as well. Listed after the email option, so that a session missing both is
    // sent to the email step.
    if (needsEmailCode(user) && hasFactor(current, SignInFactors.TOTP)) {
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

  private static boolean hasFactor(Authentication authentication, String factor) {
    return authentication.getAuthorities().stream()
        .anyMatch(authority -> factor.equals(authority.getAuthority()));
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
