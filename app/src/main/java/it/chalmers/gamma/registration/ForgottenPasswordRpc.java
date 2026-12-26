package it.chalmers.gamma.registration;

import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.FinishPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.FinishPasswordResetResponse;
import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.GetPasswordResetResponse;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetResponse;
import it.chalmers.gamma.signin.TrustedBrowsers;
import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.SIGNED_OUT)
public class ForgottenPasswordRpc implements PasswordResetServiceRpc {

  private final ForgottenPassword forgottenPassword;
  private final TrustedBrowsers trustedBrowsers;

  ForgottenPasswordRpc(ForgottenPassword forgottenPassword, TrustedBrowsers trustedBrowsers) {
    this.forgottenPassword = forgottenPassword;
    this.trustedBrowsers = trustedBrowsers;
  }

  @Override
  public RequestPasswordResetResponse requestPasswordReset(RequestPasswordResetRequest request) {
    String cidOrEmail = request.getCidOrEmail().toLowerCase(Locale.ROOT);
    if (Email.RULE.problemWith(cidOrEmail) == null) {
      this.forgottenPassword.requestLink(new Email(cidOrEmail));
    } else if (Cid.RULE.problemWith(cidOrEmail) == null) {
      this.forgottenPassword.requestLink(new Cid(cidOrEmail));
    } else {
      throw Refusal.field("cidOrEmail", "Neither a valid cid or email");
    }
    return RequestPasswordResetResponse.getDefaultInstance();
  }

  @Override
  public GetPasswordResetResponse getPasswordReset(GetPasswordResetRequest request) {
    var owner = this.forgottenPassword.owner(request.getToken());
    return GetPasswordResetResponse.newBuilder()
        .setValid(owner.isPresent())
        .setCanSetUpPasskey(owner.filter(this.forgottenPassword::canSetUpPasskey).isPresent())
        .setTrustedDays((int) TrustedBrowsers.VALIDITY.toDays())
        .build();
  }

  @Override
  public FinishPasswordResetResponse finishPasswordReset(FinishPasswordResetRequest request) {
    if (!request.getPassword().equals(request.getConfirmPassword())) {
      throw Refusal.notPossible("Please properly confirm password");
    }
    String problem = NewPassword.RULE.problemWith(request.getPassword());
    if (problem != null) throw Refusal.notPossible(problem);

    var start =
        this.forgottenPassword.setPassword(
            request.getToken(), new NewPassword(request.getPassword()));
    if (request.getRemember()) {
      this.trustedBrowsers.trust(RpcContext.request(), RpcContext.response(), start);
    }
    return FinishPasswordResetResponse.getDefaultInstance();
  }
}
