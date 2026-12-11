package it.chalmers.gamma.adapter.primary.spa;

import it.chalmers.gamma.adapter.primary.rpc.signin.ConfirmStep;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.signin.SignInMethodsFacade;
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

/**
 * The sign-in pages that do something on the server before they are shown, such as mailing a code
 * or sending the browser to another sign-in step, and the forms that start a sign-in setup session.
 * Who may open each is decided by the web security filter chain, by url.
 */
@Controller
public class SignInPagesController {

  private final EmailSignInCodes emailSignInCodes;
  private final TrustedBrowsers trustedBrowsers;
  private final CurrentSignIn currentSignIn;
  private final ConfirmStep confirmStep;
  private final SignInMethodsFacade signInMethodsFacade;
  private final UserResetPasswordFacade userResetPasswordFacade;
  private final SignInSetupSessions signInSetupSessions;
  private final SpaShell shell;

  public SignInPagesController(
      EmailSignInCodes emailSignInCodes,
      TrustedBrowsers trustedBrowsers,
      CurrentSignIn currentSignIn,
      ConfirmStep confirmStep,
      SignInMethodsFacade signInMethodsFacade,
      UserResetPasswordFacade userResetPasswordFacade,
      SignInSetupSessions signInSetupSessions,
      SpaShell shell) {
    this.emailSignInCodes = emailSignInCodes;
    this.trustedBrowsers = trustedBrowsers;
    this.currentSignIn = currentSignIn;
    this.confirmStep = confirmStep;
    this.signInMethodsFacade = signInMethodsFacade;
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

  /** Mails the code, unless one that still works was mailed already or the browser is trusted. */
  @GetMapping(EmailCodeAuthenticationFilter.URL)
  public ResponseEntity<String> getEmail(
      @RequestParam(value = "too-many-codes", required = false) String tooManyCodes,
      HttpServletRequest request,
      HttpServletResponse response,
      HttpSession session)
      throws IOException, ServletException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    UserId userId = UserId.valueOf(authentication.getName());

    // Taken before checking, so that a revocation committed after the check revokes the factor.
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

    Optional<SentCode> sent =
        PendingEmailCode.get(session, authentication.getName())
            .filter(code -> !code.isExpired(verifiedAt));
    // Too many wrong codes means new ones can't be used either.
    if (sent.isEmpty() && tooManyCodes == null) {
      this.emailSignInCodes
          .send(userId)
          .ifPresent(code -> PendingEmailCode.save(session, authentication.getName(), code));
    }
    return this.shell.page();
  }

  @PostMapping(EmailCodeAuthenticationFilter.RESEND_URL)
  public ModelAndView resendEmail(HttpSession session) {
    String name = SecurityContextHolder.getContext().getAuthentication().getName();
    Optional<SentCode> sent = PendingEmailCode.get(session, name);
    if (sent.isPresent() && !sent.get().canResend(Instant.now())) {
      return new ModelAndView("redirect:" + EmailCodeAuthenticationFilter.URL + "?wait");
    }
    // Opening the page again mails the new code.
    PendingEmailCode.clear(session);
    return new ModelAndView("redirect:" + EmailCodeAuthenticationFilter.URL + "?resent");
  }

  @GetMapping("/login/confirm")
  public Object getConfirm() {
    if (this.confirmStep.decide() instanceof ConfirmStep.GoTo(String location)) {
      return new ModelAndView("redirect:" + location);
    }
    return this.shell.page();
  }

  /**
   * The page checks the link itself, and tells when it has no token. The link is secret, so it must
   * not be kept or passed on.
   */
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
    SignInMethodsFacade.AdminRecoverySetup setup;
    try {
      setup = this.signInMethodsFacade.useAdminRecoveryLink(token);
    } catch (PasswordResetRepository.TokenNotFoundRuntimeException | IllegalArgumentException e) {
      // Without the token, the page tells that the link no longer works.
      return this.shell.page();
    }
    this.signInSetupSessions.start(
        setup.userId(),
        SignInSetupAuthentication.Reason.ADMIN_RECOVERY,
        setup.startedAt(),
        request,
        response);
    return new ModelAndView("redirect:" + SignInSetupSessions.SETUP_URL);
  }

  @PostMapping("/forgot-password/finalize/passkey")
  public Object finalizeWithPasskey(
      @RequestParam("token") String token,
      HttpServletRequest request,
      HttpServletResponse response) {
    UserResetPasswordFacade.PasskeySetup setup;
    try {
      setup = this.userResetPasswordFacade.useTokenToSetUpPasskey(token);
    } catch (PasswordResetRepository.TokenNotFoundRuntimeException | IllegalArgumentException e) {
      // The page of this url tells that the link no longer works.
      return this.shell.page();
    }
    this.signInSetupSessions.start(
        setup.userId(),
        SignInSetupAuthentication.Reason.EMAIL,
        setup.startedAt(),
        request,
        response);
    return new ModelAndView("redirect:" + SignInSetupSessions.SETUP_URL);
  }

  /** Goes on to the page that asked for signing in, like the other sign-in steps do. */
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
