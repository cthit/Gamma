package it.chalmers.gamma.adapter.primary.rpc.signin;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.common.Email.EmailValidator;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.domain.AcceptanceYear.AcceptanceYearValidator;
import it.chalmers.gamma.app.user.domain.Cid.CidValidator;
import it.chalmers.gamma.app.user.domain.FirstName.FirstNameValidator;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName.LastNameValidator;
import it.chalmers.gamma.app.user.domain.Nick.NickValidator;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword.UnencryptedPasswordValidator;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.registration.AccountRegistration;
import it.chalmers.gamma.app.user.registration.RegistrationFacade;
import it.chalmers.gamma.rpc.v1.ActivateCidRequest;
import it.chalmers.gamma.rpc.v1.ActivateCidResponse;
import it.chalmers.gamma.rpc.v1.BadRegistrationLink;
import it.chalmers.gamma.rpc.v1.CancelRegistrationRequest;
import it.chalmers.gamma.rpc.v1.CancelRegistrationResponse;
import it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailRequest;
import it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse;
import it.chalmers.gamma.rpc.v1.CreateAccountRequest;
import it.chalmers.gamma.rpc.v1.CreateAccountResponse;
import it.chalmers.gamma.rpc.v1.GetEmailConfirmationRequest;
import it.chalmers.gamma.rpc.v1.GetEmailConfirmationResponse;
import it.chalmers.gamma.rpc.v1.GetRegistrationRequest;
import it.chalmers.gamma.rpc.v1.GetRegistrationResponse;
import it.chalmers.gamma.rpc.v1.RegistrationDetailsStep;
import it.chalmers.gamma.rpc.v1.RegistrationEmailStep;
import it.chalmers.gamma.rpc.v1.RegistrationEmailTaken;
import it.chalmers.gamma.rpc.v1.RegistrationServiceRpc;
import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeRequest;
import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse;
import it.chalmers.gamma.rpc.v1.StartRegistrationRequest;
import it.chalmers.gamma.rpc.v1.StartRegistrationResponse;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.signin.SignInSetupSessions;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Year;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class RegistrationRpc implements RegistrationServiceRpc {

  private static final Logger LOGGER = LoggerFactory.getLogger(RegistrationRpc.class);

  static final String CONFIRM_EMAIL_URL = "/register/confirm-email";
  static final String ACTIVATE_CID_URL = "/activate-cid";
  static final String SIGN_IN_WITH_PASSWORD = "password";

  private static final String PENDING_REGISTRATION =
      "it.chalmers.gamma.adapter.primary.rpc.signin.RegistrationRpc.PENDING";

  private static final String NOT_UNIQUE =
      "Please double check what you have entered. Contact IT support if the problem persists.";

  private final RegistrationFacade registrations;
  private final SignInSetupSessions signInSetupSessions;
  private final TrustedBrowsers trustedBrowsers;

  public RegistrationRpc(
      RegistrationFacade registrations,
      SignInSetupSessions signInSetupSessions,
      TrustedBrowsers trustedBrowsers) {
    this.registrations = registrations;
    this.signInSetupSessions = signInSetupSessions;
    this.trustedBrowsers = trustedBrowsers;
  }

  @Override
  public ActivateCidResponse activateCid(ActivateCidRequest request) {
    new FieldErrors().check("cid", new CidValidator(), request.getCid()).throwIfAny();
    this.registrations.tryToActivateUser(request.getCid());
    return ActivateCidResponse.getDefaultInstance();
  }

  @Override
  public GetRegistrationResponse getRegistration(GetRegistrationRequest request) {
    String token = request.getToken();
    if (!isValidToken(token)) {
      return badLink();
    }

    Optional<RegistrationFacade.RegistrationView> pending =
        pending().filter(view -> view.token().equals(token));
    if (pending.isPresent() && !request.getChangeEmail()) {
      if (!pending.get().emailConfirmed()) {
        return GetRegistrationResponse.newBuilder().setLocation(CONFIRM_EMAIL_URL).build();
      }
      return GetRegistrationResponse.newBuilder()
          .setDetails(
              RegistrationDetailsStep.newBuilder()
                  .setEmail(pending.get().email())
                  .setCurrentYear(Year.now().getValue())
                  .setTrustedDays((int) TrustedBrowsers.VALIDITY.toDays()))
          .build();
    }

    return GetRegistrationResponse.newBuilder()
        .setEmail(
            RegistrationEmailStep.newBuilder()
                .setEmail(pending.map(RegistrationFacade.RegistrationView::email).orElse("")))
        .build();
  }

  @Override
  public StartRegistrationResponse startRegistration(StartRegistrationRequest request) {
    new FieldErrors().check("email", new EmailValidator(), request.getEmail()).throwIfAny();

    HttpServletRequest http = RpcContext.request();
    String id;
    try {
      id =
          this.registrations.startRegistration(
              request.getToken(), request.getEmail(), pendingId(http));
    } catch (AccountRegistration.RegistrationConflictException e) {
      LOGGER.info("An email in use was given when registering");
      throw RpcException.failedPrecondition(NOT_UNIQUE);
    } catch (UserActivationRepository.TokenNotActivatedRuntimeException
        | IllegalArgumentException e) {
      return StartRegistrationResponse.newBuilder().setBadLink(true).build();
    } catch (RegistrationFacade.TooManyRegistrationCodesException e) {
      throw RpcException.failedPrecondition(
          "No more codes can be mailed for this registration link. Request a new registration link to try again, or contact IT support for help.");
    }

    http.getSession().setAttribute(PENDING_REGISTRATION, id);
    return StartRegistrationResponse.getDefaultInstance();
  }

  @Override
  public GetEmailConfirmationResponse getEmailConfirmation(GetEmailConfirmationRequest request) {
    Optional<RegistrationFacade.RegistrationView> pending = pending();
    if (pending.isEmpty()) {
      return GetEmailConfirmationResponse.newBuilder().setLocation(ACTIVATE_CID_URL).build();
    }
    if (pending.get().emailConfirmed()) {
      return GetEmailConfirmationResponse.newBuilder()
          .setLocation(registerUrl(pending.get().token()))
          .build();
    }
    return GetEmailConfirmationResponse.newBuilder()
        .setEmail(pending.get().email())
        .setToken(pending.get().token())
        .build();
  }

  @Override
  public ConfirmRegistrationEmailResponse confirmRegistrationEmail(
      ConfirmRegistrationEmailRequest request) {
    HttpServletRequest http = RpcContext.request();
    Optional<String> id = pendingId(http);
    Optional<RegistrationFacade.RegistrationView> pending = id.flatMap(this::view);
    if (pending.isEmpty()) {
      clearPendingId(http);
      return confirmResult(ConfirmRegistrationEmailResponse.Result.RESULT_NO_REGISTRATION)
          .setLocation(ACTIVATE_CID_URL)
          .build();
    }

    try {
      this.registrations.confirmRegistrationEmail(id.get(), request.getCode());
    } catch (RegistrationFacade.WrongRegistrationCodeException e) {
      return confirmResult(ConfirmRegistrationEmailResponse.Result.RESULT_WRONG_CODE).build();
    } catch (RegistrationFacade.RegistrationCodeExpiredException e) {
      return confirmResult(ConfirmRegistrationEmailResponse.Result.RESULT_EXPIRED).build();
    } catch (RegistrationFacade.TooManyWrongRegistrationCodesException e) {
      clearPendingId(http);
      return confirmResult(ConfirmRegistrationEmailResponse.Result.RESULT_STOPPED).build();
    } catch (RegistrationFacade.RegistrationGoneException e) {
      clearPendingId(http);
      return confirmResult(ConfirmRegistrationEmailResponse.Result.RESULT_BAD_LINK).build();
    }
    return confirmResult(ConfirmRegistrationEmailResponse.Result.RESULT_CONFIRMED)
        .setLocation(registerUrl(pending.get().token()))
        .build();
  }

  @Override
  public ResendRegistrationCodeResponse resendRegistrationCode(
      ResendRegistrationCodeRequest request) {
    HttpServletRequest http = RpcContext.request();
    Optional<String> id = pendingId(http);
    if (id.isEmpty()) {
      return resendResult(ResendRegistrationCodeResponse.Result.RESULT_NO_REGISTRATION);
    }

    try {
      this.registrations.resendRegistrationCode(id.get());
    } catch (RegistrationFacade.RegistrationGoneException e) {
      clearPendingId(http);
      return resendResult(ResendRegistrationCodeResponse.Result.RESULT_NO_REGISTRATION);
    } catch (RegistrationFacade.ResendTooSoonException e) {
      return resendResult(ResendRegistrationCodeResponse.Result.RESULT_WAIT);
    } catch (RegistrationFacade.TooManyRegistrationCodesException e) {
      return resendResult(ResendRegistrationCodeResponse.Result.RESULT_TOO_MANY_SENT);
    }
    return resendResult(ResendRegistrationCodeResponse.Result.RESULT_RESENT);
  }

  @Override
  public CancelRegistrationResponse cancelRegistration(CancelRegistrationRequest request) {
    HttpServletRequest http = RpcContext.request();
    pendingId(http).ifPresent(this.registrations::cancelRegistration);
    clearPendingId(http);
    return CancelRegistrationResponse.getDefaultInstance();
  }

  @Override
  public CreateAccountResponse createAccount(CreateAccountRequest request) {
    HttpServletRequest http = RpcContext.request();
    Optional<String> id = pendingId(http);
    Optional<RegistrationFacade.RegistrationView> pending =
        id.flatMap(this::view).filter(view -> view.token().equals(request.getToken()));
    if (pending.isEmpty()) {
      id.ifPresent(this.registrations::discardRegistration);
      clearPendingId(http);
      return badCreateLink();
    }
    if (!pending.get().emailConfirmed()) {
      return CreateAccountResponse.newBuilder().setLocation(CONFIRM_EMAIL_URL).build();
    }

    boolean withPasskey = !SIGN_IN_WITH_PASSWORD.equals(request.getSignInMethod());
    FieldErrors errors =
        new FieldErrors()
            .check("nick", new NickValidator(), request.getNick())
            .check("firstName", new FirstNameValidator(), request.getFirstName())
            .check("lastName", new LastNameValidator(), request.getLastName())
            .check("acceptanceYear", new AcceptanceYearValidator(), request.getAcceptanceYear());
    if (!Language.isLanguage(request.getLanguage())) {
      errors.add("language", "Choose Swedish or English");
    }
    if (!withPasskey) {
      errors
          .check("password", new UnencryptedPasswordValidator(), request.getPassword())
          .check(
              "confirmPassword", new UnencryptedPasswordValidator(), request.getConfirmPassword());
    }
    errors.throwIfAny();

    AccountRegistration.Registered registered;
    try {
      registered =
          this.registrations.createAccount(
              id.get(),
              new AccountRegistration.NewUserByCode(
                  withPasskey ? null : request.getPassword(),
                  request.getNick(),
                  request.getFirstName(),
                  request.getLastName(),
                  request.getAcceptanceYear(),
                  request.getLanguage()),
              request.getConfirmPassword(),
              request.getAcceptUserAgreement());
    } catch (IllegalArgumentException e) {
      throw RpcException.failedPrecondition(e.getMessage());
    } catch (RegistrationFacade.EmailNotConfirmedException e) {
      return CreateAccountResponse.newBuilder().setLocation(CONFIRM_EMAIL_URL).build();
    } catch (RegistrationFacade.RegistrationGoneException
        | UserActivationRepository.TokenNotActivatedRuntimeException e) {
      clearPendingId(http);
      return badCreateLink();
    } catch (AccountRegistration.RegistrationConflictException e) {
      LOGGER.info("Some property wasn't unique when a user tried to create an account");
      clearPendingId(http);
      return CreateAccountResponse.newBuilder()
          .setEmailTaken(RegistrationEmailTaken.getDefaultInstance())
          .build();
    }
    clearPendingId(http);

    if (!registered.withPassword()) {
      this.signInSetupSessions.start(
          SessionStart.newAccount(new UserId(registered.userId())),
          SignInSetupAuthentication.Reason.NEW_ACCOUNT,
          http,
          RpcContext.response());
      return CreateAccountResponse.newBuilder().setLocation(SignInSetupSessions.SETUP_URL).build();
    }

    if (request.getRemember()) {
      this.trustedBrowsers.trust(
          http, RpcContext.response(), SessionStart.newAccount(new UserId(registered.userId())));
    }
    return CreateAccountResponse.newBuilder().setLocation("/login?account-created").build();
  }

  private boolean isValidToken(String token) {
    try {
      return !token.isBlank() && this.registrations.isValidToken(token);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private Optional<RegistrationFacade.RegistrationView> pending() {
    HttpServletRequest http = RpcContext.request();
    Optional<RegistrationFacade.RegistrationView> pending = pendingId(http).flatMap(this::view);
    if (pending.isEmpty()) {
      clearPendingId(http);
    }
    return pending;
  }

  private Optional<RegistrationFacade.RegistrationView> view(String id) {
    return this.registrations.pendingRegistration(id);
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
    return UriComponentsBuilder.fromPath("/register")
        .queryParam("token", token)
        .encode()
        .toUriString();
  }

  private static GetRegistrationResponse badLink() {
    return GetRegistrationResponse.newBuilder()
        .setBadLink(BadRegistrationLink.getDefaultInstance())
        .build();
  }

  private static CreateAccountResponse badCreateLink() {
    return CreateAccountResponse.newBuilder()
        .setBadLink(BadRegistrationLink.getDefaultInstance())
        .build();
  }

  private static ConfirmRegistrationEmailResponse.Builder confirmResult(
      ConfirmRegistrationEmailResponse.Result result) {
    return ConfirmRegistrationEmailResponse.newBuilder().setResult(result);
  }

  private static ResendRegistrationCodeResponse resendResult(
      ResendRegistrationCodeResponse.Result result) {
    return ResendRegistrationCodeResponse.newBuilder().setResult(result).build();
  }
}
