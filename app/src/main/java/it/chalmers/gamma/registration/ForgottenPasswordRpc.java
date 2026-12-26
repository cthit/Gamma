package it.chalmers.gamma.registration;

import it.chalmers.gamma.access.SignInSetupAuthentication.Reason;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.SpaShell;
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
import it.chalmers.gamma.signin.SignInSessions;
import it.chalmers.gamma.signin.TrustedBrowsers;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** The page where the link is asked for, and the one behind it. */
@Controller
@Allow(Who.SIGNED_OUT)
public class ForgottenPasswordRpc implements PasswordResetServiceRpc {

  private final ForgottenPassword forgottenPassword;
  private final TrustedBrowsers trustedBrowsers;
  private final SignInSessions sessions;
  private final SpaShell shell;

  ForgottenPasswordRpc(
      ForgottenPassword forgottenPassword,
      TrustedBrowsers trustedBrowsers,
      SignInSessions sessions,
      SpaShell shell) {
    this.forgottenPassword = forgottenPassword;
    this.trustedBrowsers = trustedBrowsers;
    this.sessions = sessions;
    this.shell = shell;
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

  /** The button for a passkey instead of a password. The page says so if the link is not valid. */
  @PostMapping("/forgot-password/finalize/passkey")
  @Nullable ResponseEntity<String> startOver(
      @RequestParam String token, HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    var start = this.forgottenPassword.startOver(token);
    if (start.isEmpty()) return this.shell.page();
    this.sessions.startSetup(start.get(), Reason.EMAIL, request, response);
    response.sendRedirect(SignInSessions.SETUP_PAGE);
    return null;
  }
}
