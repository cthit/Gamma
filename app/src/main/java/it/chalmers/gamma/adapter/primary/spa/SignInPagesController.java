package it.chalmers.gamma.adapter.primary.spa;

import it.chalmers.gamma.adapter.primary.rpc.signin.ConfirmStep;
import it.chalmers.gamma.app.signin.AdminRecovery;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.MailedCode;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.passwordreset.UserResetPasswordFacade;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.signin.CurrentSignIn;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationFilter;
import it.chalmers.gamma.security.signin.PageRedirects;
import it.chalmers.gamma.security.signin.PendingEmailCode;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.SignInSetupSessions;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class SignInPagesController {

  private final EmailSignInCodes emailSignInCodes;
  private final TrustedBrowsers trustedBrowsers;
  private final CurrentSignIn currentSignIn;
  private final ConfirmStep confirmStep;
  private final AdminRecovery adminRecovery;
  private final UserResetPasswordFacade userResetPasswordFacade;
  private final SignInSetupSessions signInSetupSessions;
  private final SpaShell shell;

  public SignInPagesController(
      EmailSignInCodes emailSignInCodes,
      TrustedBrowsers trustedBrowsers,
      CurrentSignIn currentSignIn,
      ConfirmStep confirmStep,
      AdminRecovery adminRecovery,
      UserResetPasswordFacade userResetPasswordFacade,
      SignInSetupSessions signInSetupSessions,
      SpaShell shell) {
    this.emailSignInCodes = emailSignInCodes;
    this.trustedBrowsers = trustedBrowsers;
    this.currentSignIn = currentSignIn;
    this.confirmStep = confirmStep;
    this.adminRecovery = adminRecovery;
    this.userResetPasswordFacade = userResetPasswordFacade;
    this.signInSetupSessions = signInSetupSessions;
    this.shell = shell;
  }

  @GetMapping("/login")
  public Object getLogin() {
    if (AuthenticationExtractor.getAuthentication() != null) {
      return new ModelAndView("redirect:/");
    }
    return this.shell.page();
  }

  @GetMapping(EmailCodeAuthenticationFilter.URL)
  public ResponseEntity<String> getEmail(
      @RequestParam(value = "too-many-codes", required = false) String tooManyCodes,
      HttpServletRequest request,
      HttpServletResponse response,
      HttpSession session)
      throws IOException, ServletException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    UserId userId = UserId.valueOf(authentication.getName());

    Instant verifiedAt = Instant.now();
    boolean alreadyConfirmed = SignInFactors.isRecent(authentication, SignInFactors.EMAIL);
    if (alreadyConfirmed || this.trustedBrowsers.isTrusted(request, userId)) {
      PendingEmailCode.clear(session);
      if (!alreadyConfirmed) {
        this.currentSignIn.addFactor(request, response, SignInFactors.EMAIL, verifiedAt);
      }
      continueSignIn(request, response);
      return null;
    }

    Optional<MailedCode> sent =
        PendingEmailCode.get(session, authentication.getName())
            .filter(code -> this.emailSignInCodes.isUsable(userId, code, verifiedAt));
    if (sent.isEmpty() && tooManyCodes == null) {
      this.emailSignInCodes
          .send(userId, session.getId())
          .ifPresent(code -> PendingEmailCode.save(session, authentication.getName(), code));
    }
    return this.shell.page();
  }

  @PostMapping(EmailCodeAuthenticationFilter.RESEND_URL)
  public ModelAndView resendEmail(HttpSession session) {
    String name = SecurityContextHolder.getContext().getAuthentication().getName();
    UserId userId = UserId.valueOf(name);
    Instant now = Instant.now();
    Optional<MailedCode> sent =
        PendingEmailCode.get(session, name)
            .filter(code -> this.emailSignInCodes.isUsable(userId, code, now));
    if (sent.isPresent() && !sent.get().code().canResend(now)) {
      return new ModelAndView("redirect:" + EmailCodeAuthenticationFilter.URL + "?wait");
    }
    Optional<MailedCode> next = this.emailSignInCodes.send(userId, session.getId());
    if (next.isEmpty()) {
      return new ModelAndView("redirect:" + EmailCodeAuthenticationFilter.URL + "?not-sent");
    }
    PendingEmailCode.save(session, name, next.get());
    return new ModelAndView("redirect:" + EmailCodeAuthenticationFilter.URL + "?resent");
  }

  @GetMapping("/login/confirm")
  public Object getConfirm() {
    if (this.confirmStep.decide() instanceof ConfirmStep.GoTo(String location)) {
      return new ModelAndView("redirect:" + location);
    }
    return this.shell.page();
  }

  @GetMapping("/admin-recovery")
  public ResponseEntity<String> getAdminRecovery(HttpServletResponse response) {
    sensitive(response);
    return this.shell.page();
  }

  @PostMapping("/admin-recovery")
  public Object recoverAdmin(
      @RequestParam("token") String token,
      HttpServletRequest request,
      HttpServletResponse response) {
    sensitive(response);
    SessionStart setup;
    try {
      setup = this.adminRecovery.redeem(token);
    } catch (PasswordResetRepository.TokenNotFoundRuntimeException | IllegalArgumentException e) {
      return this.shell.page();
    }
    this.signInSetupSessions.start(
        setup, SignInSetupAuthentication.Reason.ADMIN_RECOVERY, request, response);
    return new ModelAndView("redirect:" + SignInSetupSessions.SETUP_URL);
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
    this.signInSetupSessions.start(
        setup, SignInSetupAuthentication.Reason.EMAIL, request, response);
    return new ModelAndView("redirect:" + SignInSetupSessions.SETUP_URL);
  }

  private static void continueSignIn(HttpServletRequest request, HttpServletResponse response)
      throws IOException, ServletException {
    SavedRequestAwareAuthenticationSuccessHandler handler =
        new SavedRequestAwareAuthenticationSuccessHandler();
    handler.setRequestCache(PageRedirects.requestCache());
    handler.onAuthenticationSuccess(
        request, response, SecurityContextHolder.getContext().getAuthentication());
  }

  private static void sensitive(HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Referrer-Policy", "no-referrer");
  }
}
