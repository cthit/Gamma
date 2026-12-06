package it.chalmers.gamma.adapter.primary.web;

import it.chalmers.gamma.adapter.primary.web.PendingRecoveryKey.Purpose;
import it.chalmers.gamma.app.signin.SignInSetupFacade;
import it.chalmers.gamma.app.signin.SignInSetupFacade.PasswordsDontMatchException;
import it.chalmers.gamma.app.signin.SignInSetupFacade.SignInSetupDTO;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword.UnencryptedPasswordValidator;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.validation.FailedValidation;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.signin.SignInSetupSessions;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class SignInSetupController {

  private static final String PAGE = SignInSetupSessions.SETUP_URL;

  /**
   * Setups that prove who the user is without their email: an admin checked their identity, or they
   * used their recovery key. Their stored email may be one they can't read anymore.
   */
  private static final Set<SignInSetupAuthentication.Reason> PROVEN_WITHOUT_EMAIL =
      Set.of(
          SignInSetupAuthentication.Reason.ADMIN_RECOVERY,
          SignInSetupAuthentication.Reason.RECOVERY_KEY);

  private final SignInSetupFacade signInSetupFacade;
  private final SignInSetupSessions signInSetupSessions;
  private final TrustedBrowsers trustedBrowsers;

  public SignInSetupController(
      SignInSetupFacade signInSetupFacade,
      SignInSetupSessions signInSetupSessions,
      TrustedBrowsers trustedBrowsers) {
    this.signInSetupFacade = signInSetupFacade;
    this.signInSetupSessions = signInSetupSessions;
    this.trustedBrowsers = trustedBrowsers;
  }

  @GetMapping(PAGE)
  public ModelAndView getSetup(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "error", required = false) String error) {
    SignInSetupDTO setup = this.signInSetupFacade.getSetup();

    ModelAndView mv = page("pages/sign-in-setup", htmxRequest);
    mv.addObject("setup", setup);
    mv.addObject("done", setup.done());
    mv.addObject("passwordInvalid", "password-invalid".equals(error));
    mv.addObject("passwordsDontMatch", "passwords-dont-match".equals(error));
    return mv;
  }

  @PostMapping(PAGE + "/password")
  public ModelAndView setPassword(
      @RequestParam("newPassword") String newPassword,
      @RequestParam("confirmPassword") String confirmPassword,
      HttpServletRequest request,
      HttpServletResponse response) {
    if (new UnencryptedPasswordValidator().validate(newPassword) instanceof FailedValidation) {
      return redirect("?error=password-invalid");
    }

    try {
      this.signInSetupFacade.setPassword(newPassword, confirmPassword);
    } catch (PasswordsDontMatchException e) {
      return redirect("?error=passwords-dont-match");
    } catch (SignInSetupFacade.SetupDoneException | SignInSetupFacade.RecoveryKeyFirstException e) {
      return redirect("");
    }

    // Signing in with the new password asks for a code mailed to the stored email, which may be
    // the address that no longer works. This setup proved more than such a code does, so this
    // browser isn't asked, and the user can sign in here and change their email. The setup
    // started after the account's sessions were last revoked, so now is after that too.
    SignInSetupDTO setup = this.signInSetupFacade.getSetup();
    if (PROVEN_WITHOUT_EMAIL.contains(setup.reason())) {
      this.trustedBrowsers.trust(
          request,
          response,
          UserId.valueOf(SecurityContextHolder.getContext().getAuthentication().getName()),
          Instant.now());
    }
    return redirect("");
  }

  @PostMapping(PAGE + "/recovery-key")
  public ModelAndView newRecoveryKey(HttpSession session) {
    SignInSetupDTO setup = this.signInSetupFacade.getSetup();
    if (setup.done() || !setup.needsRecoveryKey()) {
      return redirect("");
    }
    PendingRecoveryKey.start(session, Purpose.SIGN_IN_SETUP);
    return redirect("/recovery-key");
  }

  @GetMapping(PAGE + "/recovery-key")
  public ModelAndView getRecoveryKey(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      HttpSession session) {
    Optional<PendingRecoveryKey> pending = PendingRecoveryKey.get(session);
    if (pending.isEmpty()) {
      return redirect("");
    }

    ModelAndView mv = page("pages/recovery-key", htmxRequest);
    mv.addObject("recoveryKey", pending.get().key().formatted());
    mv.addObject("purpose", pending.get().purpose());
    mv.addObject("baseUrl", PAGE + "/recovery-key");
    mv.addObject("cancelUrl", PAGE + "/recovery-key/cancel");
    mv.addObject("withNav", false);
    return mv;
  }

  @GetMapping(PAGE + "/recovery-key/confirm")
  public ModelAndView getConfirmRecoveryKey(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "error", required = false) String error,
      HttpSession session) {
    Optional<PendingRecoveryKey> pending = PendingRecoveryKey.get(session);
    if (pending.isEmpty()) {
      return redirect("");
    }

    ModelAndView mv = page("pages/recovery-key-confirm", htmxRequest);
    mv.addObject("purpose", pending.get().purpose());
    mv.addObject("baseUrl", PAGE + "/recovery-key");
    mv.addObject("cancelUrl", PAGE + "/recovery-key/cancel");
    mv.addObject("error", error != null);
    mv.addObject("withNav", false);
    return mv;
  }

  @PostMapping(PAGE + "/recovery-key/confirm")
  public ModelAndView confirmRecoveryKey(
      @RequestParam("recoveryKey") String typedKey, HttpSession session) {
    Optional<PendingRecoveryKey> pending =
        PendingRecoveryKey.get(session).filter(key -> key.purpose() == Purpose.SIGN_IN_SETUP);
    if (pending.isEmpty()) {
      return redirect("");
    }

    if (!pending.get().matches(typedKey)) {
      return redirect("/recovery-key/confirm?error");
    }

    PendingRecoveryKey.clear(session);
    try {
      this.signInSetupFacade.saveRecoveryKey(pending.get().key());
    } catch (SignInSetupFacade.RecoveryKeyNotNeededException e) {
      return redirect("");
    }
    return redirect("");
  }

  @PostMapping(PAGE + "/recovery-key/cancel")
  public ModelAndView cancelRecoveryKey(HttpSession session) {
    PendingRecoveryKey.clear(session);
    return redirect("");
  }

  @PostMapping(PAGE + "/finish")
  public ModelAndView finish(HttpServletRequest request, HttpServletResponse response) {
    if (!this.signInSetupFacade.getSetup().done()) {
      return redirect("");
    }

    this.signInSetupSessions.end(request, response);
    return new ModelAndView("redirect:/login?sign-in-ready");
  }

  @PostMapping(PAGE + "/cancel")
  public ModelAndView cancel(HttpServletRequest request, HttpServletResponse response) {
    SignInSetupDTO setup = this.signInSetupFacade.getSetup();
    boolean unfinishedNewAccount =
        !setup.done() && setup.reason() == SignInSetupAuthentication.Reason.NEW_ACCOUNT;
    this.signInSetupSessions.end(request, response);
    return new ModelAndView(
        unfinishedNewAccount ? "redirect:/login?account-needs-sign-in" : "redirect:/login?logout");
  }

  private static ModelAndView redirect(String path) {
    return new ModelAndView("redirect:" + PAGE + path);
  }

  private static ModelAndView page(String page, boolean htmxRequest) {
    ModelAndView mv = new ModelAndView();
    if (htmxRequest) {
      mv.setViewName(page);
    } else {
      mv.setViewName("index");
      mv.addObject("page", page);
    }
    return mv;
  }
}
