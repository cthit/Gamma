package it.chalmers.gamma.web;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.platform.SpaShell;
import it.chalmers.gamma.registration.UserResetPasswordFacade;
import it.chalmers.gamma.signin.PasswordResetRepository;
import it.chalmers.gamma.signin.SignInSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class SignInPagesController {

  private final UserResetPasswordFacade userResetPasswordFacade;
  private final SignInSessions sessions;
  private final SpaShell shell;

  public SignInPagesController(
      UserResetPasswordFacade userResetPasswordFacade, SignInSessions sessions, SpaShell shell) {
    this.userResetPasswordFacade = userResetPasswordFacade;
    this.sessions = sessions;
    this.shell = shell;
  }

  @PostMapping("/forgot-password/finalize/passkey")
  public Object finalizeWithPasskey(
      @RequestParam("token") String token,
      HttpServletRequest request,
      HttpServletResponse response) {
    SessionStart setup;
    try {
      setup = this.userResetPasswordFacade.useTokenToSetUpPasskey(token);
    } catch (PasswordResetRepository.TokenNotFoundRuntimeException | IllegalArgumentException e) {
      return this.shell.page();
    }
    this.sessions.startSetup(setup, SignInSetupAuthentication.Reason.EMAIL, request, response);
    return new ModelAndView("redirect:" + SignInSessions.SETUP_PAGE);
  }
}
