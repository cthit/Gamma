package it.chalmers.gamma.adapter.primary.rpc.signin;

import it.chalmers.gamma.app.signin.SignInConfirmation;
import it.chalmers.gamma.app.signin.SignInConfirmation.Verification;
import it.chalmers.gamma.rpc.v1.GetConfirmStepResponse;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationFilter;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.TotpAuthenticationFilter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class ConfirmStep {

  private final SignInConfirmation confirmation;

  public ConfirmStep(SignInConfirmation confirmation) {
    this.confirmation = confirmation;
  }

  public sealed interface Decision {}

  public record GoTo(String location) implements Decision {}

  public record Show(GetConfirmStepResponse page) implements Decision {}

  public Decision decide() {
    var current = SecurityContextHolder.getContext().getAuthentication();
    var factors =
        new SignInConfirmation.Factors(
            verification(current, SignInFactors.PASSWORD),
            SignInFactors.has(current, SignInFactors.PASSKEY),
            verification(current, SignInFactors.TOTP),
            SignInFactors.has(current, SignInFactors.EMAIL));
    return switch (confirmation.next(factors)) {
      case SignInConfirmation.Challenge.TOTP -> new GoTo(TotpAuthenticationFilter.URL);
      case SignInConfirmation.Challenge.EMAIL -> new GoTo(EmailCodeAuthenticationFilter.URL);
      case SignInConfirmation.Prompt prompt ->
          new Show(
              GetConfirmStepResponse.newBuilder()
                  .setCid(prompt.cid())
                  .setAdmin(prompt.methods().admin())
                  .setHasPasskeys(prompt.methods().hasPasskey())
                  .setHasPassword(prompt.methods().hasPassword())
                  .setTotpEnabled(prompt.methods().hasTotp())
                  .setPasskeyAdded(prompt.passkeyAdded())
                  .setAdminNeedsPasskey(prompt.adminNeedsPasskey())
                  .setAdminConfirmsPassword(prompt.adminConfirmsPassword())
                  .build());
    };
  }

  private static Verification verification(Authentication current, String factor) {
    if (!SignInFactors.has(current, factor)) return Verification.MISSING;
    return SignInFactors.isRecent(current, factor) ? Verification.RECENT : Verification.EARLIER;
  }
}
