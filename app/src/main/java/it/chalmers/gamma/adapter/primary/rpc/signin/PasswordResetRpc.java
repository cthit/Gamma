package it.chalmers.gamma.adapter.primary.rpc.signin;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.common.Email.EmailValidator;
import it.chalmers.gamma.app.user.domain.Cid.CidValidator;
import it.chalmers.gamma.app.user.passwordreset.RequestPasswordReset;
import it.chalmers.gamma.app.user.passwordreset.UserResetPasswordFacade;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.validation.FailedValidation;
import it.chalmers.gamma.app.validation.SuccessfulValidation;
import it.chalmers.gamma.app.validation.ValidationResult;
import it.chalmers.gamma.app.validation.Validator;
import it.chalmers.gamma.rpc.v1.FinishPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.FinishPasswordResetResponse;
import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.GetPasswordResetResponse;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetResponse;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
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

  static final class IdentifierValidator implements Validator<String> {

    @Override
    public ValidationResult validate(String value) {
      if (new CidValidator().validate(value) instanceof SuccessfulValidation
          || new EmailValidator().validate(value) instanceof SuccessfulValidation) {
        return new SuccessfulValidation();
      }
      return new FailedValidation("Neither a valid cid or email");
    }
  }

  @Override
  public RequestPasswordResetResponse requestPasswordReset(RequestPasswordResetRequest request) {
    String cidOrEmail = request.getCidOrEmail().toLowerCase(Locale.ROOT);
    new FieldErrors().check("cidOrEmail", new IdentifierValidator(), cidOrEmail).throwIfAny();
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
