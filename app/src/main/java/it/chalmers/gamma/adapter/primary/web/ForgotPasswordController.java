package it.chalmers.gamma.adapter.primary.web;

import static it.chalmers.gamma.adapter.primary.web.WebValidationHelper.validateObject;

import it.chalmers.gamma.app.common.Email.EmailValidator;
import it.chalmers.gamma.app.user.domain.Cid.CidValidator;
import it.chalmers.gamma.app.user.passwordreset.UserResetPasswordFacade;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.validation.FailedValidation;
import it.chalmers.gamma.app.validation.SuccessfulValidation;
import it.chalmers.gamma.app.validation.ValidationResult;
import it.chalmers.gamma.app.validation.Validator;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationFilter;
import it.chalmers.gamma.security.signin.SignInSetupSessions;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class ForgotPasswordController {

  private final UserResetPasswordFacade userResetPasswordFacade;
  private final SignInSetupSessions signInSetupSessions;
  private final TrustedBrowsers trustedBrowsers;

  public ForgotPasswordController(
      UserResetPasswordFacade userResetPasswordFacade,
      SignInSetupSessions signInSetupSessions,
      TrustedBrowsers trustedBrowsers) {
    this.userResetPasswordFacade = userResetPasswordFacade;
    this.signInSetupSessions = signInSetupSessions;
    this.trustedBrowsers = trustedBrowsers;
  }

  public static final class IdentifierValidator implements Validator<String> {

    @Override
    public ValidationResult validate(String value) {
      if (new CidValidator().validate(value) instanceof SuccessfulValidation) {
        return new SuccessfulValidation();
      } else if (new EmailValidator().validate(value) instanceof SuccessfulValidation) {
        return new SuccessfulValidation();
      }

      return new FailedValidation("Neither a valid cid or email");
    }
  }

  public record ForgotPassword(@ValidatedWith(IdentifierValidator.class) String cidOrEmail) {}

  public ModelAndView createGetForgotPassword(
      boolean htmxRequest, ForgotPassword form, BindingResult bindingResult, boolean hasSent) {
    ModelAndView mv = new ModelAndView();

    if (htmxRequest) {
      mv.setViewName("pages/forgot-password");
    } else {
      mv.setViewName("index");
      mv.addObject("page", "pages/forgot-password");
    }

    mv.addObject("form", form);
    mv.addObject("hasSent", hasSent);

    if (bindingResult != null && bindingResult.hasErrors()) {
      mv.addObject(BindingResult.MODEL_KEY_PREFIX + "form", bindingResult);
    }

    return mv;
  }

  @GetMapping("/forgot-password")
  public ModelAndView getForgotPassword(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest) {
    return createGetForgotPassword(htmxRequest, new ForgotPassword(""), null, false);
  }

  @PostMapping("/forgot-password")
  public ModelAndView sendForgotPassword(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      ForgotPassword form,
      final BindingResult bindingResult) {
    form = new ForgotPassword(form.cidOrEmail.toLowerCase());

    validateObject(form, bindingResult);

    if (bindingResult.hasErrors()) {
      return createGetForgotPassword(htmxRequest, form, bindingResult, false);
    }

    this.userResetPasswordFacade.startResetPasswordProcess(form.cidOrEmail);

    return createGetForgotPassword(htmxRequest, form, bindingResult, true);
  }

  public ModelAndView createGetFinalizeForgotPassword(
      boolean htmxRequest, FinalizeForgotPassword form, BindingResult bindingResult) {
    ModelAndView mv = new ModelAndView();

    if (htmxRequest) {
      mv.setViewName("pages/finalize-forgot-password");
    } else {
      mv.setViewName("index");
      mv.addObject("page", "pages/finalize-forgot-password");
    }

    mv.addObject("form", form);
    mv.addObject("trustedDays", TrustedBrowsers.VALIDITY.toDays());
    mv.addObject(
        "canSetUpPasskey",
        this.userResetPasswordFacade
            .getResetOptions(form.token)
            .map(UserResetPasswordFacade.ResetOptions::canSetUpPasskey)
            .orElse(false));

    if (bindingResult != null && bindingResult.hasErrors()) {
      mv.addObject(BindingResult.MODEL_KEY_PREFIX + "form", bindingResult);
    }

    return mv;
  }

  @GetMapping("/forgot-password/finalize")
  public ModelAndView getFinalizeForgotPassword(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "token", required = true) String token) {
    if (this.userResetPasswordFacade.getResetOptions(token).isEmpty()) {
      ModelAndView mv = new ModelAndView();
      if (htmxRequest) {
        mv.setViewName("pages/password-reset-token-bad");
      } else {
        mv.setViewName("index");
        mv.addObject("page", "pages/password-reset-token-bad");
      }

      return mv;
    }

    FinalizeForgotPassword form = new FinalizeForgotPassword(token, "", "");

    return createGetFinalizeForgotPassword(htmxRequest, form, null);
  }

  public record FinalizeForgotPassword(String token, String password, String confirmPassword) {}

  @PostMapping("/forgot-password/finalize")
  public ModelAndView finalizeForgotPassword(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      FinalizeForgotPassword form,
      BindingResult bindingResult,
      @RequestParam(value = EmailCodeAuthenticationFilter.REMEMBER_PARAMETER, required = false)
          String remember,
      HttpServletRequest request,
      HttpServletResponse response) {
    try {
      UserResetPasswordFacade.PasswordReset reset =
          this.userResetPasswordFacade.finishResetPasswordProcess(
              form.token, form.password, form.confirmPassword);
      // The link was mailed to the account, so this browser has just confirmed the email, like
      // entering a sign-in code does.
      if (remember != null) {
        this.trustedBrowsers.trust(request, response, reset.userId(), reset.emailConfirmedAt());
      }
    } catch (IllegalArgumentException e) {
      bindingResult.addError(new ObjectError("global", e.getMessage()));
    } catch (PasswordResetRepository.TokenNotFoundRuntimeException e) {
      bindingResult.addError(
          new ObjectError("global", "Token has expired, please restart the reset flow."));
    }

    if (bindingResult.hasErrors()) {
      return createGetFinalizeForgotPassword(
          htmxRequest, new FinalizeForgotPassword(form.token, "", ""), bindingResult);
    }

    return new ModelAndView("redirect:/login?password-reset");
  }

  @PostMapping("/forgot-password/finalize/passkey")
  public ModelAndView finalizeWithPasskey(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam("token") String token,
      HttpServletRequest request,
      HttpServletResponse response) {
    UserResetPasswordFacade.PasskeySetup setup;
    try {
      setup = this.userResetPasswordFacade.useTokenToSetUpPasskey(token);
    } catch (PasswordResetRepository.TokenNotFoundRuntimeException | IllegalArgumentException e) {
      ModelAndView mv = new ModelAndView();
      if (htmxRequest) {
        mv.setViewName("pages/password-reset-token-bad");
      } else {
        mv.setViewName("index");
        mv.addObject("page", "pages/password-reset-token-bad");
      }
      return mv;
    }

    this.signInSetupSessions.start(
        setup.userId(),
        SignInSetupAuthentication.Reason.EMAIL,
        setup.startedAt(),
        request,
        response);
    return new ModelAndView("redirect:" + SignInSetupSessions.SETUP_URL);
  }
}
