package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.signin.domain.SignInState.Requirement;
import it.chalmers.gamma.app.user.PublicProfiles;
import org.springframework.stereotype.Service;

@Service
public class SignInConfirmation {
  public enum Verification {
    MISSING,
    EARLIER,
    RECENT
  }

  public record Factors(Verification password, boolean passkey, Verification totp, boolean email) {}

  public sealed interface Step {}

  public enum Challenge implements Step {
    TOTP,
    EMAIL
  }

  public record Prompt(
      String cid,
      UserSignInMethods methods,
      boolean passkeyAdded,
      boolean adminNeedsPasskey,
      boolean adminConfirmsPassword)
      implements Step {}

  private final AccessGuard access;
  private final SignInRequirements requirements;
  private final PublicProfiles profiles;

  public SignInConfirmation(
      AccessGuard access, SignInRequirements requirements, PublicProfiles profiles) {
    this.access = access;
    this.requirements = requirements;
    this.profiles = profiles;
  }

  public Step next(Factors factors) {
    var user =
        switch (access.actor()) {
          case Actor.SignedIn signedIn -> signedIn.userId();
          case Actor.SigningIn signingIn -> signingIn.userId();
          case null, default -> throw new AccessGuard.AccessDeniedException();
        };
    var methods =
        requirements
            .find(user)
            .filter(account -> !account.locked())
            .orElseThrow(AccessGuard.AccessDeniedException::new);
    var profile = profiles.publicProfile(user).orElseThrow(AccessGuard.AccessDeniedException::new);
    return decide(profile.cid(), methods, factors);
  }

  static Step decide(String cid, UserSignInMethods methods, Factors factors) {
    boolean passwordOnly = factors.password() != Verification.MISSING && !factors.passkey();
    boolean enrolling = methods.admin() && !methods.hasPasskey();
    boolean recent = factors.password() == Verification.RECENT;
    if (enrolling && recent && methods.hasTotp() && factors.totp() != Verification.RECENT)
      return Challenge.TOTP;
    if (passwordOnly && !methods.hasPasskey() && factors.totp() == Verification.MISSING) {
      var requirement = methods.requirement(enrolling);
      if (requirement == Requirement.PASSWORD_AND_TOTP) return Challenge.TOTP;
      if (requirement == Requirement.PASSWORD_AND_EMAIL && !factors.email()) return Challenge.EMAIL;
    }
    return new Prompt(
        cid,
        methods,
        passwordOnly && !methods.hasPassword() && methods.hasPasskey(),
        methods.admin() && passwordOnly,
        enrolling && methods.hasPassword() && !recent);
  }
}
