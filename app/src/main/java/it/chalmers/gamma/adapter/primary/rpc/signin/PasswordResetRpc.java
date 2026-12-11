package it.chalmers.gamma.adapter.primary.rpc.signin;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.common.Email.EmailValidator;
import it.chalmers.gamma.app.user.domain.Cid.CidValidator;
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

/**
 * Resetting a forgotten password with a link mailed to the account. Setting up a passkey with the
 * link instead starts a sign-in setup session, so the page posts that to Gamma itself (see {@code
 * SignInPagesController}). Only without signing in (see {@code RpcAccessRules}), and the facade
 * checks that too.
 */
@Component
public class PasswordResetRpc implements PasswordResetServiceRpc {

  private final UserResetPasswordFacade userResetPasswordFacade;
  private final TrustedBrowsers trustedBrowsers;

  public PasswordResetRpc(
      UserResetPasswordFacade userResetPasswordFacade, TrustedBrowsers trustedBrowsers) {
    this.userResetPasswordFacade = userResetPasswordFacade;
    this.trustedBrowsers = trustedBrowsers;
  }

  /** A cid or an email. */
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

  /** Mails a link when the account exists, without telling whether it does. */
  @Override
  public RequestPasswordResetResponse requestPasswordReset(RequestPasswordResetRequest request) {
    String cidOrEmail = request.getCidOrEmail().toLowerCase(Locale.ROOT);
    new FieldErrors().check("cidOrEmail", new IdentifierValidator(), cidOrEmail).throwIfAny();
    this.userResetPasswordFacade.startResetPasswordProcess(cidOrEmail);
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
      UserResetPasswordFacade.PasswordReset reset =
          this.userResetPasswordFacade.finishResetPasswordProcess(
              request.getToken(), request.getPassword(), request.getConfirmPassword());
      // The link was mailed to the account, so this browser has just confirmed the email, like
      // entering a sign-in code does.
      if (request.getRemember()) {
        this.trustedBrowsers.trust(
            RpcContext.request(), RpcContext.response(), reset.userId(), reset.emailConfirmedAt());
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
