package it.chalmers.gamma.adapter.primary.web;

import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.signin.SignInMethodsFacade;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.GammaAuthentication;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.CurrentSignIn;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationFilter;
import it.chalmers.gamma.security.signin.HtmxAwareRedirects;
import it.chalmers.gamma.security.signin.PendingEmailCode;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class LoginController {

  private final SignInMethodsFacade signInMethodsFacade;
  private final EmailSignInCodes emailSignInCodes;
  private final TrustedBrowsers trustedBrowsers;
  private final CurrentSignIn currentSignIn;

  public LoginController(
      SignInMethodsFacade signInMethodsFacade,
      EmailSignInCodes emailSignInCodes,
      TrustedBrowsers trustedBrowsers,
      CurrentSignIn currentSignIn) {
    this.signInMethodsFacade = signInMethodsFacade;
    this.emailSignInCodes = emailSignInCodes;
    this.trustedBrowsers = trustedBrowsers;
    this.currentSignIn = currentSignIn;
  }

  @GetMapping("/login")
  public ModelAndView getLogin(
      @RequestParam(value = "error", required = false) String error,
      @RequestParam(value = "logout", required = false) String logout,
      @RequestParam(value = "authorizing", required = false) String authorizing,
      @RequestParam(value = "deleted", required = false) String deleted,
      @RequestParam(value = "account-created", required = false) String accountCreated,
      @RequestParam(value = "account-needs-sign-in", required = false) String accountNeedsSignIn,
      @RequestParam(value = "password-reset", required = false) String passwordReset,
      @RequestParam(value = "security-changed", required = false) String securityChanged,
      @RequestParam(value = "sign-in-ready", required = false) String signInReady,
      @RequestParam(value = "sign-in-setup-expired", required = false) String setupExpired,
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "throttle", required = false) String throttle,
      HttpServletResponse response) {

    GammaAuthentication auth = AuthenticationExtractor.getAuthentication();
    if (auth != null) {
      return new ModelAndView("redirect:/");
    }

    ModelAndView mv = page("pages/login", htmxRequest, response);

    mv.addObject("error", error);
    mv.addObject("logout", logout);
    mv.addObject("authorizing", authorizing != null);
    mv.addObject("deleted", deleted != null);
    mv.addObject("throttle", throttle != null);
    mv.addObject("accountCreated", accountCreated != null);
    mv.addObject("accountNeedsSignIn", accountNeedsSignIn != null);
    mv.addObject("passwordReset", passwordReset != null);
    mv.addObject("securityChanged", securityChanged != null);
    mv.addObject("signInReady", signInReady != null);
    mv.addObject("setupExpired", setupExpired != null);

    return mv;
  }

  @GetMapping("/login/totp")
  public ModelAndView getTotp(
      @RequestParam(value = "error", required = false) String error,
      @RequestParam(value = "too-many-codes", required = false) String tooManyCodes,
      @RequestParam(value = "throttle", required = false) String throttle,
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      HttpServletResponse response) {
    ModelAndView mv = page("pages/login-totp", htmxRequest, response);
    mv.addObject("error", error != null);
    mv.addObject("tooManyCodes", tooManyCodes != null);
    mv.addObject("throttle", throttle != null);
    return mv;
  }

  @GetMapping(EmailCodeAuthenticationFilter.URL)
  public ModelAndView getEmail(
      @RequestParam(value = "error", required = false) String error,
      @RequestParam(value = "expired", required = false) String expired,
      @RequestParam(value = "too-many-codes", required = false) String tooManyCodes,
      @RequestParam(value = "throttle", required = false) String throttle,
      @RequestParam(value = "resent", required = false) String resent,
      @RequestParam(value = "wait", required = false) String wait,
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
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
    // Opening the page mails a code, unless one that still works was mailed already. Too many wrong
    // codes means new ones can't be used either.
    if (sent.isEmpty() && tooManyCodes == null) {
      sent = this.emailSignInCodes.send(userId);
      sent.ifPresent(code -> PendingEmailCode.save(session, authentication.getName(), code));
    }

    ModelAndView mv = page("pages/login-email", htmxRequest, response);
    mv.addObject("maskedEmail", this.emailSignInCodes.maskedEmail(userId).orElse(null));
    mv.addObject("sent", sent.isPresent());
    mv.addObject("error", error != null);
    mv.addObject("expired", expired != null);
    mv.addObject("tooManyCodes", tooManyCodes != null);
    mv.addObject("throttle", throttle != null);
    mv.addObject("resent", resent != null);
    mv.addObject("wait", wait != null);
    mv.addObject("trustedDays", TrustedBrowsers.VALIDITY.toDays());
    return mv;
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
  public ModelAndView getConfirm(
      @RequestParam(value = "error", required = false) String error,
      @RequestParam(value = "throttle", required = false) String throttle,
      @RequestParam(value = "passkey-added", required = false) String passkeyAdded,
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      HttpServletResponse response) {
    ModelAndView mv = page("pages/login-confirm", htmxRequest, response);

    SignInMethodsFacade.SignInMethodsDTO methods = this.signInMethodsFacade.getMine();
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    boolean signedInWithPassword = hasFactor(authentication, SignInFactors.PASSWORD);
    boolean signedInWithoutPasskey =
        signedInWithPassword && !hasFactor(authentication, SignInFactors.PASSKEY);

    boolean adminAddingFirstPasskey = methods.isAdmin() && !methods.hasPasskeys();
    boolean passwordRecent = SignInFactors.isRecent(authentication, SignInFactors.PASSWORD);
    if (adminAddingFirstPasskey
        && passwordRecent
        && methods.totpEnabled()
        && !SignInFactors.isRecent(authentication, SignInFactors.TOTP)) {
      return new ModelAndView("redirect:/login/totp");
    }

    // A session that has given the password but not the code yet hasn't signed in, so it doesn't
    // get to see the account's sign-in methods.
    if (signedInWithPassword
        && methods.hasPassword()
        && methods.totpEnabled()
        && !methods.hasPasskeys()
        && !hasFactor(authentication, SignInFactors.TOTP)
        && !hasFactor(authentication, SignInFactors.PASSKEY)) {
      return new ModelAndView("redirect:/login/totp");
    }

    if (signedInWithPassword
        && methods.hasPassword()
        && !methods.isAdmin()
        && !methods.totpEnabled()
        && !methods.hasPasskeys()
        && !hasFactor(authentication, SignInFactors.EMAIL)
        && !hasFactor(authentication, SignInFactors.TOTP)
        && !hasFactor(authentication, SignInFactors.PASSKEY)) {
      return new ModelAndView("redirect:" + EmailCodeAuthenticationFilter.URL);
    }

    String cid = null;
    if (AuthenticationExtractor.getAuthentication() instanceof UserAuthentication user) {
      cid = user.gammaUser().cid().value();
    }

    mv.addObject("methods", methods);
    mv.addObject("cid", cid);
    mv.addObject("error", error != null);
    mv.addObject("throttle", throttle != null);
    mv.addObject(
        "passkeyAdded",
        passkeyAdded != null
            || (signedInWithoutPasskey && !methods.hasPassword() && methods.hasPasskeys()));
    mv.addObject("adminNeedsPasskey", methods.isAdmin() && signedInWithoutPasskey);
    mv.addObject(
        "adminConfirmsPassword",
        adminAddingFirstPasskey && methods.hasPassword() && !passwordRecent);

    return mv;
  }

  @GetMapping("/login/recovery")
  public ModelAndView getRecovery(
      @RequestParam(value = "error", required = false) String error,
      @RequestParam(value = "throttle", required = false) String throttle,
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      HttpServletResponse response) {
    ModelAndView mv = page("pages/login-recovery", htmxRequest, response);
    mv.addObject("error", error != null);
    mv.addObject("throttle", throttle != null);
    return mv;
  }

  /** Goes on to the page that asked for signing in, like the other sign-in steps do. */
  private static void continueSignIn(HttpServletRequest request, HttpServletResponse response)
      throws IOException, ServletException {
    SavedRequestAwareAuthenticationSuccessHandler handler =
        new SavedRequestAwareAuthenticationSuccessHandler();
    handler.setRequestCache(HtmxAwareRedirects.requestCache());
    handler.onAuthenticationSuccess(
        request, response, SecurityContextHolder.getContext().getAuthentication());
  }

  private static boolean hasFactor(Authentication authentication, String factor) {
    return authentication != null
        && authentication.getAuthorities().stream()
            .anyMatch(authority -> factor.equals(authority.getAuthority()));
  }

  private static ModelAndView page(String page, boolean htmxRequest, HttpServletResponse response) {
    ModelAndView mv = new ModelAndView();
    if (htmxRequest) {
      mv.setViewName(page);
    } else {
      mv.setViewName("index");
      mv.addObject("page", page);
    }

    response.addHeader("HX-Retarget", "body");
    response.addHeader("HX-Reswap", "innerHTML");

    return mv;
  }
}
