package it.chalmers.gamma.adapter.primary.web;

import static it.chalmers.gamma.adapter.primary.web.WebValidationHelper.validateObject;

import it.chalmers.gamma.app.common.Email.EmailValidator;
import it.chalmers.gamma.app.user.UserCreationFacade;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.domain.AcceptanceYear.AcceptanceYearValidator;
import it.chalmers.gamma.app.user.domain.Cid.CidValidator;
import it.chalmers.gamma.app.user.domain.FirstName.FirstNameValidator;
import it.chalmers.gamma.app.user.domain.LastName.LastNameValidator;
import it.chalmers.gamma.app.user.domain.Nick.NickValidator;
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
import java.time.Year;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class RegisterAccountController {

  private final UserCreationFacade userCreationFacade;
  private final SignInSetupSessions signInSetupSessions;
  private final TrustedBrowsers trustedBrowsers;

  private static final Logger LOGGER =
      LoggerFactory.getLogger(RegisterAccountController.class.getName());

  public RegisterAccountController(
      UserCreationFacade userCreationFacade,
      SignInSetupSessions signInSetupSessions,
      TrustedBrowsers trustedBrowsers) {
    this.userCreationFacade = userCreationFacade;
    this.signInSetupSessions = signInSetupSessions;
    this.trustedBrowsers = trustedBrowsers;
  }

  public ModelAndView createGetActivateCid(
      boolean htmxRequest, ActivateCidForm form, BindingResult bindingResult) {
    ModelAndView mv = new ModelAndView();
    if (htmxRequest) {
      mv.setViewName("register-account/activate-cid");
    } else {
      mv.setViewName("index");
      mv.addObject("page", "register-account/activate-cid");
    }

    if (form == null) {
      form = new ActivateCidForm("");
    }
    mv.addObject("form", form);

    if (bindingResult != null && bindingResult.hasErrors()) {
      mv.addObject(BindingResult.MODEL_KEY_PREFIX + "form", bindingResult);
    }

    return mv;
  }

  @GetMapping("/activate-cid")
  public ModelAndView getActivateCid(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "cancelled", required = false) String cancelled) {
    ModelAndView mv = createGetActivateCid(htmxRequest, null, null);
    mv.addObject("cancelled", cancelled != null);
    return mv;
  }

  @PostMapping("/activate-cid")
  public ModelAndView activateCid(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      ActivateCidForm form,
      BindingResult bindingResult) {

    validateObject(form, bindingResult);

    if (bindingResult.hasErrors()) {
      return createGetActivateCid(htmxRequest, form, bindingResult);
    } else {
      this.userCreationFacade.tryToActivateUser(form.cid);
      return new ModelAndView("redirect:/email-sent");
    }
  }

  public record ActivateCidForm(@ValidatedWith(CidValidator.class) String cid) {}

  @GetMapping("/email-sent")
  public ModelAndView getEmailSent(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest) {
    ModelAndView mv = new ModelAndView();

    mv.setViewName("register-account/email-sent");

    return mv;
  }

  public ModelAndView createGetRegister(
      boolean htmxRequest, CreateAccountForm form, BindingResult bindingResult) {
    ModelAndView mv = new ModelAndView();

    if (htmxRequest) {
      mv.setViewName("register-account/register-account");
    } else {
      mv.setViewName("index");
      mv.addObject("page", "register-account/register-account");
    }

    mv.addObject("form", form);

    if (bindingResult != null && bindingResult.hasErrors()) {
      mv.addObject(BindingResult.MODEL_KEY_PREFIX + "form", bindingResult);
    }

    return mv;
  }

  @GetMapping("/register")
  public ModelAndView getRegister(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "token", required = true) String token,
      HttpServletRequest request) {
    if (!this.userCreationFacade.isValidToken(token)) {
      return page(htmxRequest, "pages/register-account-token-bad");
    }

    // Coming back from the code page to change the email keeps what was entered, but the password.
    CreateAccountForm form =
        pending(request)
            .filter(pending -> pending.token().equals(token))
            .map(RegisterAccountController::formOf)
            .orElseGet(() ->
                new CreateAccountForm(
                    token,
                    SIGN_IN_WITH_PASSKEY,
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    Year.now().getValue(),
                    "SV",
                    false));

    return createGetRegister(htmxRequest, form, null);
  }

  @PostMapping("/register")
  public ModelAndView registerAccount(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      CreateAccountForm form,
      BindingResult bindingResult,
      HttpServletRequest request) {

    validateObject(form, bindingResult);

    boolean withPasskey = !SIGN_IN_WITH_PASSWORD.equals(form.signInMethod);
    if (!withPasskey) {
      validatePassword(form.password, "password", bindingResult);
      validatePassword(form.confirmPassword, "confirmPassword", bindingResult);
    }

    if (!bindingResult.hasErrors()) {
      try {
        String id =
            this.userCreationFacade.startRegistration(
                new UserCreationFacade.NewUserByCode(
                    withPasskey ? null : form.password,
                    form.nick,
                    form.firstName,
                    form.lastName,
                    form.email,
                    form.acceptanceYear,
                    form.language),
                form.code,
                form.confirmPassword,
                form.acceptUserAgreement);
        // A registration started again replaces the one before it, on the same link.
        pendingId(request).ifPresent(this.userCreationFacade::discardRegistration);
        // The session only holds the id. The details are kept apart and expire with the link.
        request.getSession().setAttribute(PENDING_REGISTRATION, id);
        return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL);
      } catch (UserCreationFacade.SomePropertyNotUniqueRuntimeException e) {
        bindingResult.addError(notUniqueError());
        LOGGER.info(
            "Some property wasn't unique when a user tried to create an account. More info on debug level...");
        LOGGER.debug(e.getMessage());
      } catch (IllegalArgumentException e) {
        throw new RuntimeException(e);
      } catch (UserActivationRepository.TokenNotActivatedRuntimeException e) {
        bindingResult.addError(tokenExpiredError());
      } catch (UserCreationFacade.TooManyRegistrationCodesException e) {
        bindingResult.addError(
            new ObjectError(
                "global",
                "No more codes can be mailed for this registration link. Request a new registration link to try again, or contact ita@chalmers.it for help."));
      }
    }

    return createGetRegister(htmxRequest, form, bindingResult);
  }

  @GetMapping(CONFIRM_EMAIL_URL)
  public ModelAndView getConfirmEmail(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "error", required = false) String error,
      @RequestParam(value = "expired", required = false) String expired,
      @RequestParam(value = "too-many-sent", required = false) String tooManySent,
      @RequestParam(value = "resent", required = false) String resent,
      @RequestParam(value = "wait", required = false) String wait,
      HttpServletRequest request) {
    Optional<UserCreationFacade.RegistrationView> pending = pending(request);
    if (pending.isEmpty()) {
      return new ModelAndView("redirect:/activate-cid");
    }

    ModelAndView mv = page(htmxRequest, "register-account/confirm-email");
    mv.addObject("email", pending.get().details().email());
    mv.addObject("token", pending.get().token());
    mv.addObject("withPassword", pending.get().withPassword());
    mv.addObject("trustedDays", TrustedBrowsers.VALIDITY.toDays());
    mv.addObject("error", error != null);
    mv.addObject("expired", expired != null);
    mv.addObject("tooManySent", tooManySent != null);
    mv.addObject("resent", resent != null);
    mv.addObject("wait", wait != null);
    return mv;
  }

  @PostMapping(CONFIRM_EMAIL_URL)
  public ModelAndView confirmEmail(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "code", required = false) String code,
      @RequestParam(value = "remember", required = false) String remember,
      HttpServletRequest request,
      HttpServletResponse response) {
    Optional<String> id = pendingId(request);
    Optional<UserCreationFacade.RegistrationView> pending = id.flatMap(this::view);
    if (pending.isEmpty()) {
      clearPendingId(request);
      return new ModelAndView("redirect:/activate-cid");
    }

    Instant startedAt = Instant.now();
    UserCreationFacade.Registered registered;
    try {
      registered = this.userCreationFacade.finishRegistration(id.get(), code);
    } catch (UserCreationFacade.WrongRegistrationCodeException e) {
      return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL + "?error");
    } catch (UserCreationFacade.RegistrationCodeExpiredException e) {
      return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL + "?expired");
    } catch (UserCreationFacade.TooManyWrongRegistrationCodesException e) {
      clearPendingId(request);
      return page(htmxRequest, "register-account/registration-stopped");
    } catch (UserCreationFacade.RegistrationGoneException
        | UserActivationRepository.TokenNotActivatedRuntimeException e) {
      clearPendingId(request);
      return page(htmxRequest, "pages/register-account-token-bad");
    } catch (UserCreationFacade.SomePropertyNotUniqueRuntimeException e) {
      // Someone else took the email or the cid while the code was on its way.
      LOGGER.info("Some property wasn't unique when a user confirmed the email of a new account");
      clearPendingId(request);
      CreateAccountForm form = formOf(pending.get());
      BindingResult bindingResult = new BeanPropertyBindingResult(form, "form");
      bindingResult.addError(notUniqueError());
      return createGetRegister(htmxRequest, form, bindingResult);
    }
    clearPendingId(request);

    if (!registered.withPassword()) {
      this.signInSetupSessions.start(
          registered.userId(),
          SignInSetupAuthentication.Reason.NEW_ACCOUNT,
          startedAt,
          request,
          response);
      return new ModelAndView("redirect:" + SignInSetupSessions.SETUP_URL);
    }

    if (remember != null) {
      this.trustedBrowsers.trust(request, response, new UserId(registered.userId()), Instant.now());
    }
    return new ModelAndView("redirect:/login?account-created");
  }

  @PostMapping(CONFIRM_EMAIL_URL + "/resend")
  public ModelAndView resendCode(HttpServletRequest request) {
    Optional<String> id = pendingId(request);
    if (id.isEmpty()) {
      return new ModelAndView("redirect:/activate-cid");
    }

    try {
      this.userCreationFacade.resendRegistrationCode(id.get());
    } catch (UserCreationFacade.RegistrationGoneException e) {
      clearPendingId(request);
      return new ModelAndView("redirect:/activate-cid");
    } catch (UserCreationFacade.ResendTooSoonException e) {
      return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL + "?wait");
    } catch (UserCreationFacade.TooManyRegistrationCodesException e) {
      return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL + "?too-many-sent");
    }
    return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL + "?resent");
  }

  /** Deletes what was entered, for example on a shared computer. */
  @PostMapping(CONFIRM_EMAIL_URL + "/cancel")
  public ModelAndView cancelRegistration(HttpServletRequest request) {
    cancelPending(request);
    return new ModelAndView("redirect:/activate-cid?cancelled");
  }

  private Optional<UserCreationFacade.RegistrationView> pending(HttpServletRequest request) {
    Optional<UserCreationFacade.RegistrationView> pending = pendingId(request).flatMap(this::view);
    if (pending.isEmpty()) {
      clearPendingId(request);
    }
    return pending;
  }

  private Optional<UserCreationFacade.RegistrationView> view(String id) {
    return this.userCreationFacade.pendingRegistration(id);
  }

  private void cancelPending(HttpServletRequest request) {
    pendingId(request).ifPresent(this.userCreationFacade::cancelRegistration);
    clearPendingId(request);
  }

  private static Optional<String> pendingId(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    if (session != null && session.getAttribute(PENDING_REGISTRATION) instanceof String id) {
      return Optional.of(id);
    }
    return Optional.empty();
  }

  private static void clearPendingId(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    if (session != null) {
      session.removeAttribute(PENDING_REGISTRATION);
    }
  }

  private static CreateAccountForm formOf(UserCreationFacade.RegistrationView pending) {
    return new CreateAccountForm(
        pending.token(),
        pending.withPassword() ? SIGN_IN_WITH_PASSWORD : SIGN_IN_WITH_PASSKEY,
        "",
        "",
        pending.details().nick(),
        pending.details().firstName(),
        pending.details().lastName(),
        pending.details().email(),
        pending.details().acceptanceYear(),
        pending.details().language(),
        false);
  }

  private static ObjectError notUniqueError() {
    return new ObjectError(
        "global",
        "Please double check what you have entered. Please send an email to ita@chalmers.it if your issues persist.");
  }

  private static ObjectError tokenExpiredError() {
    return new ObjectError(
        "global", "Token not valid anymore. Please request a new registration url.");
  }

  private static ModelAndView page(boolean htmxRequest, String name) {
    ModelAndView mv = new ModelAndView();
    if (htmxRequest) {
      mv.setViewName(name);
    } else {
      mv.setViewName("index");
      mv.addObject("page", name);
    }
    return mv;
  }

  private static void validatePassword(String password, String field, BindingResult bindingResult) {
    if (new UnencryptedPasswordValidator().validate(password) instanceof FailedValidation failed) {
      bindingResult.addError(new FieldError("form", field, failed.message()));
    }
  }

  public static final String CONFIRM_EMAIL_URL = "/register/confirm-email";

  private static final String PENDING_REGISTRATION =
      RegisterAccountController.class.getName() + ".PENDING";

  public static final String SIGN_IN_WITH_PASSKEY = "passkey";

  public static final String SIGN_IN_WITH_PASSWORD = "password";

  public record CreateAccountForm(
      String code,
      String signInMethod,
      String password,
      String confirmPassword,
      @ValidatedWith(NickValidator.class) String nick,
      @ValidatedWith(FirstNameValidator.class) String firstName,
      @ValidatedWith(LastNameValidator.class) String lastName,
      @ValidatedWith(EmailValidator.class) String email,
      @ValidatedWith(AcceptanceYearValidator.class) int acceptanceYear,
      String language,
      boolean acceptUserAgreement) {}
}
