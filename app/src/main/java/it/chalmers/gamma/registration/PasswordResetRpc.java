package it.chalmers.gamma.registration;

import static it.chalmers.gamma.platform.Rule.that;

import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.FinishPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.FinishPasswordResetResponse;
import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.GetPasswordResetResponse;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetResponse;
import it.chalmers.gamma.signin.PasswordResetRepository;
import it.chalmers.gamma.signin.TrustedBrowsers;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.SIGNED_OUT)
public class PasswordResetRpc implements PasswordResetServiceRpc {

  private final RequestPasswordReset requests;
  private final UserResetPasswordFacade userResetPasswordFacade;
  private final TrustedBrowsers trustedBrowsers;

  public PasswordResetRpc(
      RequestPasswordReset requests,
      UserResetPasswordFacade userResetPasswordFacade,
      TrustedBrowsers trustedBrowsers) {
    this.requests = requests;
    this.userResetPasswordFacade = userResetPasswordFacade;
    this.trustedBrowsers = trustedBrowsers;
  }

  private static final Rule CID_OR_EMAIL =
      that(
          value -> Cid.RULE.problemWith(value) == null || Email.RULE.problemWith(value) == null,
          "Neither a valid cid or email");

  @Override
  public RequestPasswordResetResponse requestPasswordReset(RequestPasswordResetRequest request) {
    String cidOrEmail = request.getCidOrEmail().toLowerCase(Locale.ROOT);
    new FieldErrors().check("cidOrEmail", CID_OR_EMAIL, cidOrEmail).throwIfAny();
    requests.request(cidOrEmail);
    return RequestPasswordResetResponse.getDefaultInstance();
  }

  @Override
  public GetPasswordResetResponse getPasswordReset(GetPasswordResetRequest request) {
    Optional<UserResetPasswordFacade.ResetOptions> options = resetOptions(request.getToken());
    return GetPasswordResetResponse.newBuilder()
        .setValid(options.isPresent())
        .setCanSetUpPasskey(
            options.map(UserResetPasswordFacade.ResetOptions::canSetUpPasskey).orElse(false))
        .setTrustedDays((int) TrustedBrowsers.VALIDITY.toDays())
        .build();
  }

  @Override
  public FinishPasswordResetResponse finishPasswordReset(FinishPasswordResetRequest request) {
    try {
      var reset =
          this.userResetPasswordFacade.finishResetPasswordProcess(
              request.getToken(), request.getPassword(), request.getConfirmPassword());
      if (request.getRemember()) {
        this.trustedBrowsers.trust(RpcContext.request(), RpcContext.response(), reset);
      }
    } catch (IllegalArgumentException e) {
      throw RpcException.failedPrecondition(e.getMessage());
    } catch (PasswordResetRepository.TokenNotFoundRuntimeException e) {
      throw RpcException.failedPrecondition("Token has expired, please restart the reset flow.");
    }
    return FinishPasswordResetResponse.getDefaultInstance();
  }

  private Optional<UserResetPasswordFacade.ResetOptions> resetOptions(String token) {
    if (token.isBlank()) {
      return Optional.empty();
    }
    try {
      return this.userResetPasswordFacade.getResetOptions(token);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
