package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.signin.domain.SignInState.Requirement;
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

  public SignInConfirmation(AccessGuard access, SignInRequirements requirements) {
    this.access = access;
    this.requirements = requirements;
  }

  public Step next(Factors factors) {
    var user =
        switch (access.actor()) {
          case Actor.SignedIn signedIn -> signedIn.gammaUser();
          case Actor.SigningIn signingIn -> signingIn.gammaUser();
          case null, default -> throw new AccessGuard.AccessDeniedException();
        };
    var methods =
        requirements
            .find(user.id())
            .filter(account -> !account.locked())
            .orElseThrow(AccessGuard.AccessDeniedException::new);
    return decide(user.cid().value(), methods, factors);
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
