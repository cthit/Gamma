package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.GetConfirmStepRequest;
import it.chalmers.gamma.rpc.v1.GetConfirmStepResponse;
import it.chalmers.gamma.rpc.v1.GetEmailCodeStepRequest;
import it.chalmers.gamma.rpc.v1.GetEmailCodeStepResponse;
import it.chalmers.gamma.rpc.v1.SignInStepServiceRpc;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class SignInStepRpc implements SignInStepServiceRpc {

  private final EmailSignInCodes emailSignInCodes;
  private final ConfirmStep confirmStep;

  public SignInStepRpc(EmailSignInCodes emailSignInCodes, ConfirmStep confirmStep) {
    this.emailSignInCodes = emailSignInCodes;
    this.confirmStep = confirmStep;
  }

  @Override
  @Allow(Who.SIGNING_IN_WITH_EMAIL)
  public GetEmailCodeStepResponse getEmailCodeStep(GetEmailCodeStepRequest request) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    UserId userId = UserId.valueOf(authentication.getName());
    HttpSession session = RpcContext.request().getSession(false);
    Instant now = Instant.now();
    boolean sent =
        session != null
            && PendingEmailCode.get(session, authentication.getName())
                .filter(code -> this.emailSignInCodes.isUsable(userId, code, now))
                .isPresent();

    GetEmailCodeStepResponse.Builder response =
        GetEmailCodeStepResponse.newBuilder()
            .setSent(sent)
            .setTrustedDays((int) TrustedBrowsers.VALIDITY.toDays());
    this.emailSignInCodes.maskedEmail(userId).ifPresent(response::setMaskedEmail);
    return response.build();
  }

  @Override
  @Allow(Who.SIGNING_IN)
  public GetConfirmStepResponse getConfirmStep(GetConfirmStepRequest request) {
    return switch (this.confirmStep.decide()) {
      case ConfirmStep.GoTo(String location) -> throw RpcException.redirect(location);
      case ConfirmStep.Show(GetConfirmStepResponse page) -> page;
    };
  }
}
