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
import org.springframework.web.util.UriComponentsBuilder;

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

  private ModelAndView emailPage(
      boolean htmxRequest, RegisterEmailForm form, BindingResult bindingResult) {
    ModelAndView mv = page(htmxRequest, "register-account/register-email");
    mv.addObject("form", form);
    if (bindingResult != null && bindingResult.hasErrors()) {
      mv.addObject(BindingResult.MODEL_KEY_PREFIX + "form", bindingResult);
    }
    return mv;
  }

  private ModelAndView detailsPage(
      boolean htmxRequest,
      CreateAccountForm form,
      BindingResult bindingResult,
      UserCreationFacade.RegistrationView pending) {
    ModelAndView mv = page(htmxRequest, "register-account/register-account");
    mv.addObject("form", form);
    mv.addObject("email", pending.email());
    mv.addObject("trustedDays", TrustedBrowsers.VALIDITY.toDays());
    if (bindingResult != null && bindingResult.hasErrors()) {
      mv.addObject(BindingResult.MODEL_KEY_PREFIX + "form", bindingResult);
    }
    return mv;
  }

  /**
   * The registration link first asks for the email, then for the code mailed to it, and only then
   * for the rest of the account. Until the account is created, only the email and the code are
   * kept.
   */
  @GetMapping("/register")
  public ModelAndView getRegister(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "token", required = true) String token,
      @RequestParam(value = "change-email", required = false) String changeEmail,
      HttpServletRequest request) {
    if (!this.userCreationFacade.isValidToken(token)) {
      return page(htmxRequest, "pages/register-account-token-bad");
    }

    Optional<UserCreationFacade.RegistrationView> pending =
        pending(request).filter(view -> view.token().equals(token));
    if (pending.isPresent() && changeEmail == null) {
      if (!pending.get().emailConfirmed()) {
        return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL);
      }
      return detailsPage(htmxRequest, newDetailsForm(token), null, pending.get());
    }

    return emailPage(
        htmxRequest,
        new RegisterEmailForm(
            token, pending.map(UserCreationFacade.RegistrationView::email).orElse("")),
        null);
  }

  @PostMapping(EMAIL_URL)
  public ModelAndView registerEmail(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      RegisterEmailForm form,
      BindingResult bindingResult,
      HttpServletRequest request) {
    validateObject(form, bindingResult);

    if (!bindingResult.hasErrors()) {
      try {
        String id = this.userCreationFacade.startRegistration(form.token, form.email);
        // A registration started again replaces the one before it, on the same link.
        pendingId(request).ifPresent(this.userCreationFacade::discardRegistration);
        // The session only holds the id. The email is kept apart and expires with the link.
        request.getSession().setAttribute(PENDING_REGISTRATION, id);
        return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL);
      } catch (UserCreationFacade.SomePropertyNotUniqueRuntimeException e) {
        bindingResult.addError(notUniqueError());
        LOGGER.info("An email in use was given when registering");
      } catch (UserActivationRepository.TokenNotActivatedRuntimeException e) {
        return page(htmxRequest, "pages/register-account-token-bad");
      } catch (UserCreationFacade.TooManyRegistrationCodesException e) {
        bindingResult.addError(
            new ObjectError(
                "global",
                "No more codes can be mailed for this registration link. Request a new registration link to try again, or contact ita@chalmers.it for help."));
      }
    }

    return emailPage(htmxRequest, form, bindingResult);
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
    if (pending.get().emailConfirmed()) {
      return new ModelAndView("redirect:" + registerUrl(pending.get().token()));
    }

    ModelAndView mv = page(htmxRequest, "register-account/confirm-email");
    mv.addObject("email", pending.get().email());
    mv.addObject("token", pending.get().token());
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
      HttpServletRequest request) {
    Optional<String> id = pendingId(request);
    Optional<UserCreationFacade.RegistrationView> pending = id.flatMap(this::view);
    if (pending.isEmpty()) {
      clearPendingId(request);
      return new ModelAndView("redirect:/activate-cid");
    }

    try {
      this.userCreationFacade.confirmRegistrationEmail(id.get(), code);
    } catch (UserCreationFacade.WrongRegistrationCodeException e) {
      return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL + "?error");
    } catch (UserCreationFacade.RegistrationCodeExpiredException e) {
      return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL + "?expired");
    } catch (UserCreationFacade.TooManyWrongRegistrationCodesException e) {
      clearPendingId(request);
      return page(htmxRequest, "register-account/registration-stopped");
    } catch (UserCreationFacade.RegistrationGoneException e) {
      clearPendingId(request);
      return page(htmxRequest, "pages/register-account-token-bad");
    }
    return new ModelAndView("redirect:" + registerUrl(pending.get().token()));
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

  @PostMapping("/register")
  public ModelAndView registerAccount(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      CreateAccountForm form,
      BindingResult bindingResult,
      HttpServletRequest request,
      HttpServletResponse response) {
    Optional<String> id = pendingId(request);
    Optional<UserCreationFacade.RegistrationView> pending =
        id.flatMap(this::view).filter(view -> view.token().equals(form.code));
    if (pending.isEmpty()) {
      // Not the link this browser's registration was started with, so that one is given up.
      id.ifPresent(this.userCreationFacade::discardRegistration);
      clearPendingId(request);
      return page(htmxRequest, "pages/register-account-token-bad");
    }
    if (!pending.get().emailConfirmed()) {
      return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL);
    }

    validateObject(form, bindingResult);

    boolean withPasskey = !SIGN_IN_WITH_PASSWORD.equals(form.signInMethod);
    if (!withPasskey) {
      validatePassword(form.password, "password", bindingResult);
      validatePassword(form.confirmPassword, "confirmPassword", bindingResult);
    }
    if (bindingResult.hasErrors()) {
      return detailsPage(htmxRequest, form, bindingResult, pending.get());
    }

    Instant startedAt = Instant.now();
    UserCreationFacade.Registered registered;
    try {
      registered =
          this.userCreationFacade.createAccount(
              id.get(),
              new UserCreationFacade.NewUserByCode(
                  withPasskey ? null : form.password,
                  form.nick,
                  form.firstName,
                  form.lastName,
                  form.acceptanceYear,
                  form.language),
              form.confirmPassword,
              form.acceptUserAgreement);
    } catch (IllegalArgumentException e) {
      throw new RuntimeException(e);
    } catch (UserCreationFacade.EmailNotConfirmedException e) {
      return new ModelAndView("redirect:" + CONFIRM_EMAIL_URL);
    } catch (UserCreationFacade.RegistrationGoneException
        | UserActivationRepository.TokenNotActivatedRuntimeException e) {
      clearPendingId(request);
      return page(htmxRequest, "pages/register-account-token-bad");
    } catch (UserCreationFacade.SomePropertyNotUniqueRuntimeException e) {
      // Someone else took the email or the cid since it was confirmed. Creating the account was
      // rolled back, so the link still works and another email can be given.
      LOGGER.info("Some property wasn't unique when a user tried to create an account");
      clearPendingId(request);
      RegisterEmailForm emailForm = new RegisterEmailForm(form.code, "");
      BindingResult emailErrors = new BeanPropertyBindingResult(emailForm, "form");
      emailErrors.addError(notUniqueError());
      return emailPage(htmxRequest, emailForm, emailErrors);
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

    if (form.remember) {
      this.trustedBrowsers.trust(request, response, new UserId(registered.userId()), Instant.now());
    }
    return new ModelAndView("redirect:/login?account-created");
  }

  /** Deletes what was entered, for example on a shared computer. */
  @PostMapping(CANCEL_URL)
  public ModelAndView cancelRegistration(HttpServletRequest request) {
    pendingId(request).ifPresent(this.userCreationFacade::cancelRegistration);
    clearPendingId(request);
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

  private static String registerUrl(String token) {
    return UriComponentsBuilder.fromPath("/register").queryParam("token", token).toUriString();
  }

  private static CreateAccountForm newDetailsForm(String token) {
    return new CreateAccountForm(
        token, SIGN_IN_WITH_PASSKEY, "", "", "", "", "", Year.now().getValue(), "SV", false, false);
  }

  private static ObjectError notUniqueError() {
    return new ObjectError(
        "global",
        "Please double check what you have entered. Please send an email to ita@chalmers.it if your issues persist.");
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

  public static final String EMAIL_URL = "/register/email";

  public static final String CONFIRM_EMAIL_URL = "/register/confirm-email";

  public static final String CANCEL_URL = "/register/cancel";

  private static final String PENDING_REGISTRATION =
      RegisterAccountController.class.getName() + ".PENDING";

  public static final String SIGN_IN_WITH_PASSKEY = "passkey";

  public static final String SIGN_IN_WITH_PASSWORD = "password";

  public record RegisterEmailForm(
      String token, @ValidatedWith(EmailValidator.class) String email) {}

  public record CreateAccountForm(
      String code,
      String signInMethod,
      String password,
      String confirmPassword,
      @ValidatedWith(NickValidator.class) String nick,
      @ValidatedWith(FirstNameValidator.class) String firstName,
      @ValidatedWith(LastNameValidator.class) String lastName,
      @ValidatedWith(AcceptanceYearValidator.class) int acceptanceYear,
      String language,
      boolean acceptUserAgreement,
      boolean remember) {}
}
