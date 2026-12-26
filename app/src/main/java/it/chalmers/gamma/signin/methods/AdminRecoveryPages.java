package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.SignInSetupAuthentication.Reason;
import it.chalmers.gamma.platform.SpaShell;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.AdminRecoveryServiceRpc;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryResponse;
import it.chalmers.gamma.signin.SignInSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** The page behind the link of an {@link AdminRecovery}. */
@Controller
@Allow(Who.SIGNED_OUT)
class AdminRecoveryPages implements AdminRecoveryServiceRpc {

  private final AdminRecovery recovery;
  private final SignInSessions sessions;
  private final SpaShell shell;

  AdminRecoveryPages(AdminRecovery recovery, SignInSessions sessions, SpaShell shell) {
    this.recovery = recovery;
    this.sessions = sessions;
    this.shell = shell;
  }

  @GetMapping("/admin-recovery")
  ResponseEntity<String> page(HttpServletResponse response) {
    keepSecret(response);
    return this.shell.page();
  }

  @Override
  public GetAdminRecoveryResponse getAdminRecovery(GetAdminRecoveryRequest request) {
    return GetAdminRecoveryResponse.newBuilder()
        .setValid(this.recovery.isValid(request.getToken()))
        .build();
  }

  /** The page says so itself if the link is not valid. */
  @PostMapping("/admin-recovery")
  @Nullable ResponseEntity<String> start(
      @RequestParam String token, HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    keepSecret(response);
    var start = this.recovery.redeem(token);
    if (start.isEmpty()) return this.shell.page();
    this.sessions.startSetup(start.get(), Reason.ADMIN_RECOVERY, request, response);
    response.sendRedirect(SignInSessions.SETUP_PAGE);
    return null;
  }

  /** The address has the token. */
  private static void keepSecret(HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Referrer-Policy", "no-referrer");
  }
}
