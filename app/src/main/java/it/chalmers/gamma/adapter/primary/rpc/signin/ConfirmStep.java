package it.chalmers.gamma.adapter.primary.rpc.signin;

import it.chalmers.gamma.app.signin.SignInMethodsFacade;
import it.chalmers.gamma.rpc.v1.GetConfirmStepResponse;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.SigningInAuthentication;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationFilter;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.TotpAuthenticationFilter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * What the confirm step ({@code /login/confirm}) shows, or the step a session must take first. Both
 * the page and its data follow this, so that a session that hasn't finished signing in never sees
 * the account's sign-in methods.
 */
@Component
public class ConfirmStep {

  private final SignInMethodsFacade signInMethodsFacade;

  public ConfirmStep(SignInMethodsFacade signInMethodsFacade) {
    this.signInMethodsFacade = signInMethodsFacade;
  }

  public sealed interface Decision {}

  /** Another sign-in step comes first. */
  public record GoTo(String location) implements Decision {}

  public record Show(GetConfirmStepResponse page) implements Decision {}

  public Decision decide() {
    SignInMethodsFacade.SignInMethodsDTO methods = this.signInMethodsFacade.getMineAtSignInStep();
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    boolean signedInWithPassword = hasFactor(authentication, SignInFactors.PASSWORD);
    boolean signedInWithoutPasskey =
        signedInWithPassword && !hasFactor(authentication, SignInFactors.PASSKEY);

    boolean adminAddingFirstPasskey = methods.isAdmin() && !methods.hasPasskeys();
    boolean passwordRecent = SignInFactors.isRecent(authentication, SignInFactors.PASSWORD);
    if (adminAddingFirstPasskey
        && passwordRecent
        && methods.totpEnabled()
        && !SignInFactors.isRecent(authentication, SignInFactors.TOTP)) {
      return new GoTo(TotpAuthenticationFilter.URL);
    }

    // A session that has given the password but not the code yet hasn't signed in, so it doesn't
    // get to see the account's sign-in methods.
    if (signedInWithPassword
        && methods.hasPassword()
        && methods.totpEnabled()
        && !methods.hasPasskeys()
        && !hasFactor(authentication, SignInFactors.TOTP)
        && !hasFactor(authentication, SignInFactors.PASSKEY)) {
      return new GoTo(TotpAuthenticationFilter.URL);
    }

    if (signedInWithPassword
        && methods.hasPassword()
        && !methods.isAdmin()
        && !methods.totpEnabled()
        && !methods.hasPasskeys()
        && !hasFactor(authentication, SignInFactors.EMAIL)
        && !hasFactor(authentication, SignInFactors.TOTP)
        && !hasFactor(authentication, SignInFactors.PASSKEY)) {
      return new GoTo(EmailCodeAuthenticationFilter.URL);
    }

    String cid =
        switch (AuthenticationExtractor.getAuthentication()) {
          case UserAuthentication user -> user.gammaUser().cid().value();
          case SigningInAuthentication user -> user.gammaUser().cid().value();
          case null, default -> "";
        };

    return new Show(
        GetConfirmStepResponse.newBuilder()
            .setCid(cid)
            .setAdmin(methods.isAdmin())
            .setHasPasskeys(methods.hasPasskeys())
            .setHasPassword(methods.hasPassword())
            .setTotpEnabled(methods.totpEnabled())
            .setPasskeyAdded(
                signedInWithoutPasskey && !methods.hasPassword() && methods.hasPasskeys())
            .setAdminNeedsPasskey(methods.isAdmin() && signedInWithoutPasskey)
            .setAdminConfirmsPassword(
                adminAddingFirstPasskey && methods.hasPassword() && !passwordRecent)
            .build());
  }

  private static boolean hasFactor(Authentication authentication, String factor) {
    return authentication != null
        && authentication.getAuthorities().stream()
            .anyMatch(authority -> factor.equals(authority.getAuthority()));
  }
}
