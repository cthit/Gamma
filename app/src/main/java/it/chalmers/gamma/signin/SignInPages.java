package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.SignInSetupAuthentication.Reason;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.SpaShell;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The steps of signing in. The browser posts these forms itself, so the answers are redirects.
 *
 * <p>Signing in with a password goes like this:
 *
 * <ol>
 *   <li>Spring Security checks the password that is posted to {@code /login}, as {@link
 *       SignInSecurity} has set it up. The session has then shown {@link Factor#PASSWORD}.
 *   <li>The browser is sent to the page that was asked for from the start, see {@link SavedPages}.
 *   <li>{@link SignInAccess} finds that a code is missing, and {@link SignInSecurity} redirects to
 *       the step for it: here {@link #TOTP} or {@link #EMAIL}.
 *   <li>The right code adds a factor to the session, and the browser is sent to the page again.
 *   <li>Now it is enough, and {@link CallerFilter} makes the caller a member.
 * </ol>
 *
 * <p>A passkey needs no code. No code is mailed either to a browser that they have said is theirs,
 * see {@link TrustedBrowsers}. {@link #CONFIRM} is for someone who is signed in and has to show
 * again that it is them. Nobody is sent to {@link #RECOVERY}. It is a link on the first page, for
 * someone who has nothing else left.
 *
 * <p>What went wrong is said to the page in its address, such as {@code ?error}.
 */
@Controller
class SignInPages {

  static final String LOGIN = "/login";
  static final String TOTP = "/login/totp";
  static final String EMAIL = "/login/email";
  static final String RESEND = "/login/email/resend";
  static final String CONFIRM = "/login/confirm";
  static final String RECOVERY = "/login/recovery";

  /** The form of {@link #CONFIRM} is the one of {@link #LOGIN}, with this field. */
  static final String CONFIRMING = "confirming";

  private final SignInAccess access;
  private final SignInSessions sessions;
  private final SignInLimits limits;
  private final AuthenticatorApps apps;
  private final EmailSignInCodes emailCodes;
  private final TrustedBrowsers trustedBrowsers;
  private final ConfirmStep confirmStep;
  private final RecoveryKeySignIn recoveryKeys;
  private final SpaShell shell;
  private final SavedRequestAwareAuthenticationSuccessHandler toSavedPage =
      new SavedRequestAwareAuthenticationSuccessHandler();

  SignInPages(
      SignInAccess access,
      SignInSessions sessions,
      SignInLimits limits,
      AuthenticatorApps apps,
      EmailSignInCodes emailCodes,
      TrustedBrowsers trustedBrowsers,
      ConfirmStep confirmStep,
      RecoveryKeySignIn recoveryKeys,
      SpaShell shell) {
    this.access = access;
    this.sessions = sessions;
    this.limits = limits;
    this.apps = apps;
    this.emailCodes = emailCodes;
    this.trustedBrowsers = trustedBrowsers;
    this.confirmStep = confirmStep;
    this.recoveryKeys = recoveryKeys;
    this.shell = shell;
    this.toSavedPage.setRequestCache(new SavedPages());
  }

  @GetMapping(LOGIN)
  @Nullable ResponseEntity<String> login(HttpServletResponse response) throws IOException {
    if (Caller.current() instanceof Caller.Nobody) return this.shell.page();
    response.sendRedirect("/");
    return null;
  }

  @PostMapping(TOTP)
  void enterAppCode(
      @RequestParam(defaultValue = "") String code,
      HttpServletRequest request,
      HttpServletResponse response)
      throws IOException, ServletException {
    var shownAt = Instant.now();
    if (!isAllowed(this.access.signingInWithTotp(), request)) {
      response.sendRedirect(TOTP + "?error");
      return;
    }
    var user = whoSignsIn();
    switch (this.limits.checkAppCode(user, () -> this.apps.use(user, code))) {
      case RIGHT -> goOn(Factor.TOTP, shownAt, request, response);
      case WRONG -> response.sendRedirect(TOTP + "?error");
      case TOO_MANY -> response.sendRedirect(TOTP + "?too-many-codes");
    }
  }

  /** Mails a code, unless they already have one or don't need it. */
  @GetMapping(EMAIL)
  @Nullable ResponseEntity<String> mailedCode(
      @RequestParam(name = "too-many-codes", required = false) @Nullable String tooManyCodes,
      HttpServletRequest request,
      HttpServletResponse response)
      throws IOException, ServletException {
    var shownAt = Instant.now();
    var user = whoSignsIn();
    var session = request.getSession();
    boolean isShown =
        Factor.EMAIL.isRecentIn(SecurityContextHolder.getContext().getAuthentication());
    if (isShown || this.trustedBrowsers.isTrusted(request, user)) {
      PendingEmailCode.removeFrom(session);
      if (!isShown) this.sessions.addFactor(Factor.EMAIL, shownAt, request, response);
      toSavedPage(request, response);
      return null;
    }
    boolean mayGetCode = tooManyCodes == null;
    if (mayGetCode && this.emailCodes.pending(user, session).isEmpty()) {
      this.emailCodes.send(user, session);
    }
    return this.shell.page();
  }

  @PostMapping(RESEND)
  void resendMailedCode(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    var user = whoSignsIn();
    var session = request.getSession();
    var pending = this.emailCodes.pending(user, session);
    if (pending.isPresent() && !pending.get().canResend(Instant.now())) {
      response.sendRedirect(EMAIL + "?wait");
      return;
    }
    boolean sent = this.emailCodes.send(user, session);
    response.sendRedirect(EMAIL + (sent ? "?resent" : "?not-sent"));
  }

  @PostMapping(EMAIL)
  void enterMailedCode(
      @RequestParam(defaultValue = "") String code,
      @RequestParam(required = false) @Nullable String remember,
      HttpServletRequest request,
      HttpServletResponse response)
      throws IOException, ServletException {
    var shownAt = Instant.now();
    if (!isAllowed(this.access.signingInWithEmail(), request)) {
      response.sendRedirect(EMAIL + "?error");
      return;
    }
    var user = whoSignsIn();
    var session = request.getSession();
    switch (this.emailCodes.check(user, session, code)) {
      case RIGHT -> {
        PendingEmailCode.removeFrom(session);
        if (remember != null) this.trustedBrowsers.trustSignIn(shownAt, request, response);
        goOn(Factor.EMAIL, shownAt, request, response);
      }
      case WRONG -> response.sendRedirect(EMAIL + "?error");
      case TOO_MANY -> response.sendRedirect(EMAIL + "?too-many-codes");
      case EXPIRED -> response.sendRedirect(EMAIL + "?expired");
    }
  }

  @GetMapping(CONFIRM)
  @Nullable ResponseEntity<String> confirm(HttpServletResponse response) throws IOException {
    if (this.confirmStep.next() instanceof ConfirmStep.OtherStep(String location)) {
      response.sendRedirect(location);
      return null;
    }
    return this.shell.page();
  }

  @PostMapping(RECOVERY)
  void enterRecoveryKey(
      @RequestParam(defaultValue = "") String username,
      @RequestParam(defaultValue = "") String recoveryKey,
      HttpServletRequest request,
      HttpServletResponse response)
      throws IOException {
    var start = this.recoveryKeys.start(username, recoveryKey);
    if (start.isEmpty()) {
      response.sendRedirect(RECOVERY + "?error");
      return;
    }
    this.sessions.startSetup(start.get(), Reason.RECOVERY_KEY, request, response);
    response.sendRedirect(SignInSessions.SETUP_PAGE);
  }

  private static boolean isAllowed(
      AuthorizationManager<HttpServletRequest> rule, HttpServletRequest request) {
    var session = SecurityContextHolder.getContext().getAuthentication();
    var result = rule.authorize(() -> session, request);
    return result != null && result.isGranted();
  }

  static UserId whoSignsIn() {
    return UserId.valueOf(SecurityContextHolder.getContext().getAuthentication().getName());
  }

  private void goOn(
      Factor factor, Instant shownAt, HttpServletRequest request, HttpServletResponse response)
      throws IOException, ServletException {
    LoginThrottlingFilter.uncount(request);
    this.sessions.renew(request, response);
    this.sessions.addFactor(factor, shownAt, request, response);
    toSavedPage(request, response);
  }

  private void toSavedPage(HttpServletRequest request, HttpServletResponse response)
      throws IOException, ServletException {
    this.toSavedPage.onAuthenticationSuccess(
        request, response, SecurityContextHolder.getContext().getAuthentication());
  }
}
