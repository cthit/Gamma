package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.GetConfirmStepRequest;
import it.chalmers.gamma.rpc.v1.GetConfirmStepResponse;
import it.chalmers.gamma.rpc.v1.GetEmailCodeStepRequest;
import it.chalmers.gamma.rpc.v1.GetEmailCodeStepResponse;
import it.chalmers.gamma.rpc.v1.SignInStepServiceRpc;
import org.springframework.stereotype.Component;

/** What the pages of {@link SignInPages} show. */
@Component
class SignInStepRpc implements SignInStepServiceRpc {

  private final EmailSignInCodes emailCodes;
  private final ConfirmStep confirmStep;

  SignInStepRpc(EmailSignInCodes emailCodes, ConfirmStep confirmStep) {
    this.emailCodes = emailCodes;
    this.confirmStep = confirmStep;
  }

  @Override
  @Allow(Who.SIGNING_IN_WITH_EMAIL)
  public GetEmailCodeStepResponse getEmailCodeStep(GetEmailCodeStepRequest request) {
    var user = SignInPages.whoSignsIn();
    var session = RpcContext.request().getSession(false);
    var response =
        GetEmailCodeStepResponse.newBuilder()
            .setSent(this.emailCodes.pending(user, session).isPresent())
            .setTrustedDays((int) TrustedBrowsers.VALIDITY.toDays());
    this.emailCodes.maskedEmail(user).ifPresent(response::setMaskedEmail);
    return response.build();
  }

  @Override
  @Allow(Who.SIGNING_IN)
  public GetConfirmStepResponse getConfirmStep(GetConfirmStepRequest request) {
    return switch (this.confirmStep.next()) {
      case ConfirmStep.OtherStep(String location) -> throw RpcException.redirect(location);
      case ConfirmStep.Question question ->
          GetConfirmStepResponse.newBuilder()
              .setCid(question.cid())
              .setAdmin(question.methods().admin())
              .setHasPasskeys(question.methods().hasPasskey())
              .setHasPassword(question.methods().hasPassword())
              .setTotpEnabled(question.methods().hasTotp())
              .setPasskeyAdded(question.passkeyAdded())
              .setAdminNeedsPasskey(question.adminNeedsPasskey())
              .setAdminConfirmsPassword(question.adminConfirmsPassword())
              .build();
    };
  }
}
