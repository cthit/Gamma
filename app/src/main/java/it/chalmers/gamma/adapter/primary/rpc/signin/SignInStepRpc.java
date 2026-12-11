package it.chalmers.gamma.adapter.primary.rpc.signin;

import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.GetConfirmStepRequest;
import it.chalmers.gamma.rpc.v1.GetConfirmStepResponse;
import it.chalmers.gamma.rpc.v1.GetEmailCodeStepRequest;
import it.chalmers.gamma.rpc.v1.GetEmailCodeStepResponse;
import it.chalmers.gamma.rpc.v1.SignInStepServiceRpc;
import it.chalmers.gamma.security.signin.PendingEmailCode;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * What the sign-in steps show. Who may call these is decided like for the steps' pages: only a
 * session that is at that step (see {@code RpcAccessRules}).
 */
@Component
public class SignInStepRpc implements SignInStepServiceRpc {

  private final EmailSignInCodes emailSignInCodes;
  private final ConfirmStep confirmStep;

  public SignInStepRpc(EmailSignInCodes emailSignInCodes, ConfirmStep confirmStep) {
    this.emailSignInCodes = emailSignInCodes;
    this.confirmStep = confirmStep;
  }

  @Override
  public GetEmailCodeStepResponse getEmailCodeStep(GetEmailCodeStepRequest request) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    UserId userId = UserId.valueOf(authentication.getName());
    // The page mailed the code when it was opened (see SignInPagesController).
    HttpSession session = RpcContext.request().getSession(false);
    Instant now = Instant.now();
    boolean sent =
        session != null
            && PendingEmailCode.get(session, authentication.getName())
                .filter(code -> !code.isExpired(now))
                .isPresent();

    GetEmailCodeStepResponse.Builder response =
        GetEmailCodeStepResponse.newBuilder()
            .setSent(sent)
            .setTrustedDays((int) TrustedBrowsers.VALIDITY.toDays());
    this.emailSignInCodes.maskedEmail(userId).ifPresent(response::setMaskedEmail);
    return response.build();
  }

  @Override
  public GetConfirmStepResponse getConfirmStep(GetConfirmStepRequest request) {
    return switch (this.confirmStep.decide()) {
      case ConfirmStep.GoTo(String location) -> throw RpcException.redirect(location);
      case ConfirmStep.Show(GetConfirmStepResponse page) -> page;
    };
  }
}
