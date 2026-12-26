package it.chalmers.gamma.registration;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.people.PersonRules;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.Who;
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
import it.chalmers.gamma.signin.SignInSetupSessions;
import it.chalmers.gamma.signin.TrustedBrowsers;
import java.time.Year;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The pages where people create their own account. {@link Registration} tells the steps.
 *
 * <p>The session remembers which registration the browser has begun. It is forgotten as soon as it
 * can't be finished, and the person is sent back to the start.
 */
@Component
@Allow(Who.SIGNED_OUT)
public class RegistrationRpc implements RegistrationServiceRpc {

  private static final String START_URL = "/activate-cid";
  private static final String CONFIRM_EMAIL_URL = "/register/confirm-email";

  /** Sessions that began before an update have it by this name, which was once a class. */
  private static final String ID_IN_SESSION =
      "it.chalmers.gamma.adapter.primary.rpc.signin.RegistrationRpc.PENDING";

  private final Registration registration;
  private final SignInSetupSessions signInSetupSessions;
  private final TrustedBrowsers trustedBrowsers;

  RegistrationRpc(
      Registration registration,
      SignInSetupSessions signInSetupSessions,
      TrustedBrowsers trustedBrowsers) {
    this.registration = registration;
    this.signInSetupSessions = signInSetupSessions;
    this.trustedBrowsers = trustedBrowsers;
  }

  @Override
  public ActivateCidResponse activateCid(ActivateCidRequest request) {
    new FieldErrors().check("cid", Cid.RULE, request.getCid()).throwIfAny();
    this.registration.mailLink(new Cid(request.getCid()));
    return ActivateCidResponse.getDefaultInstance();
  }

  @Override
  public GetRegistrationResponse getRegistration(GetRegistrationRequest request) {
    var response = GetRegistrationResponse.newBuilder();
    if (!this.registration.isLinkValid(request.getToken())) {
      return response.setBadLink(BadRegistrationLink.getDefaultInstance()).build();
    }
    var begun = begun().filter(pending -> pending.token().equals(request.getToken()));
    if (begun.isEmpty() || request.getChangeEmail()) {
      String email = begun.map(pending -> pending.email().value()).orElse("");
      return response.setEmail(RegistrationEmailStep.newBuilder().setEmail(email)).build();
    }
    if (!begun.get().emailConfirmed()) return response.setLocation(CONFIRM_EMAIL_URL).build();
    return response
        .setDetails(
            RegistrationDetailsStep.newBuilder()
                .setEmail(begun.get().email().value())
                .setCurrentYear(Year.now().getValue())
                .setTrustedDays((int) TrustedBrowsers.VALIDITY.toDays()))
        .build();
  }

  @Override
  public StartRegistrationResponse startRegistration(StartRegistrationRequest request) {
    new FieldErrors().check("email", Email.RULE, request.getEmail()).throwIfAny();
    var id =
        this.registration.start(request.getToken(), new Email(request.getEmail()), idInSession());
    if (id.isEmpty()) return StartRegistrationResponse.newBuilder().setBadLink(true).build();
    RpcContext.request().getSession().setAttribute(ID_IN_SESSION, id.get());
    return StartRegistrationResponse.getDefaultInstance();
  }

  @Override
  public GetEmailConfirmationResponse getEmailConfirmation(GetEmailConfirmationRequest request) {
    var response = GetEmailConfirmationResponse.newBuilder();
    var begun = begun();
    if (begun.isEmpty()) return response.setLocation(START_URL).build();
    if (begun.get().emailConfirmed()) return response.setLocation(detailsUrl(begun.get())).build();
    return response.setEmail(begun.get().email().value()).setToken(begun.get().token()).build();
  }

  @Override
  public ConfirmRegistrationEmailResponse confirmRegistrationEmail(
      ConfirmRegistrationEmailRequest request) {
    var response = ConfirmRegistrationEmailResponse.newBuilder();
    var begun = begun();
    if (begun.isEmpty()) {
      return response
          .setResult(ConfirmRegistrationEmailResponse.Result.RESULT_NO_REGISTRATION)
          .setLocation(START_URL)
          .build();
    }
    switch (this.registration.confirmEmail(begun.get().id(), request.getCode())) {
      case CONFIRMED ->
          response
              .setResult(ConfirmRegistrationEmailResponse.Result.RESULT_CONFIRMED)
              .setLocation(detailsUrl(begun.get()));
      case WRONG -> response.setResult(ConfirmRegistrationEmailResponse.Result.RESULT_WRONG_CODE);
      case EXPIRED -> response.setResult(ConfirmRegistrationEmailResponse.Result.RESULT_EXPIRED);
      case TOO_MANY_WRONG -> {
        forgetId();
        response.setResult(ConfirmRegistrationEmailResponse.Result.RESULT_STOPPED);
      }
      case NO_REGISTRATION -> {
        forgetId();
        response.setResult(ConfirmRegistrationEmailResponse.Result.RESULT_BAD_LINK);
      }
    }
    return response.build();
  }

  @Override
  public ResendRegistrationCodeResponse resendRegistrationCode(
      ResendRegistrationCodeRequest request) {
    var resent =
        idInSession()
            .map(this.registration::resendCode)
            .orElse(Registration.Resent.NO_REGISTRATION);
    if (resent == Registration.Resent.NO_REGISTRATION) forgetId();
    return ResendRegistrationCodeResponse.newBuilder()
        .setResult(
            switch (resent) {
              case SENT -> ResendRegistrationCodeResponse.Result.RESULT_RESENT;
              case TOO_SOON -> ResendRegistrationCodeResponse.Result.RESULT_WAIT;
              case TOO_MANY -> ResendRegistrationCodeResponse.Result.RESULT_TOO_MANY_SENT;
              case NO_REGISTRATION -> ResendRegistrationCodeResponse.Result.RESULT_NO_REGISTRATION;
            })
        .build();
  }

  @Override
  public CancelRegistrationResponse cancelRegistration(CancelRegistrationRequest request) {
    idInSession().ifPresent(this.registration::cancel);
    forgetId();
    return CancelRegistrationResponse.getDefaultInstance();
  }

  @Override
  public CreateAccountResponse createAccount(CreateAccountRequest request) {
    var id = idInSession();
    var begun = begun().filter(pending -> pending.token().equals(request.getToken()));
    if (begun.isEmpty()) {
      // Perhaps the form of another link. The address was confirmed for one cid only.
      id.ifPresent(this.registration::giveUp);
      forgetId();
      return badLink();
    }
    if (!begun.get().emailConfirmed()) return goTo(CONFIRM_EMAIL_URL);

    boolean withPassword = request.getSignInMethod().equals("password");
    check(request, withPassword);
    var outcome =
        this.registration.createAccount(
            begun.get().id(),
            new Person.Profile(
                request.getNick(),
                request.getFirstName(),
                request.getLastName(),
                Language.orNull(request.getLanguage())),
            request.getAcceptanceYear(),
            withPassword ? new NewPassword(request.getPassword()) : null);
    forgetId();
    return switch (outcome) {
      case Registration.Outcome.NoRegistration() -> badLink();
      case Registration.Outcome.Taken() ->
          CreateAccountResponse.newBuilder()
              .setEmailTaken(RegistrationEmailTaken.getDefaultInstance())
              .build();
      case Registration.Outcome.Created(var user) ->
          withPassword ? goToSignIn(user, request.getRemember()) : goToAddPasskey(user);
    };
  }

  private static void check(CreateAccountRequest request, boolean withPassword) {
    var errors =
        new FieldErrors()
            .check("nick", PersonRules.NAME, request.getNick())
            .check("firstName", PersonRules.NAME, request.getFirstName())
            .check("lastName", PersonRules.NAME, request.getLastName())
            .check(
                "acceptanceYear",
                PersonRules.ACCEPTANCE_YEAR,
                String.valueOf(request.getAcceptanceYear()))
            .check("language", PersonRules.LANGUAGE, request.getLanguage());
    if (withPassword) {
      errors
          .check("password", NewPassword.RULE, request.getPassword())
          .check("confirmPassword", NewPassword.RULE, request.getConfirmPassword());
    }
    errors.throwIfAny();
    if (withPassword && !request.getPassword().equals(request.getConfirmPassword())) {
      throw Refusal.notPossible("Password not confirmed");
    }
    if (!request.getAcceptUserAgreement()) throw Refusal.notPossible("Must accept user agreement");
  }

  private CreateAccountResponse goToSignIn(UserId user, boolean remember) {
    if (remember) {
      this.trustedBrowsers.trust(
          RpcContext.request(), RpcContext.response(), SessionStart.newAccount(user));
    }
    return goTo("/login?account-created");
  }

  private CreateAccountResponse goToAddPasskey(UserId user) {
    this.signInSetupSessions.start(
        SessionStart.newAccount(user),
        SignInSetupAuthentication.Reason.NEW_ACCOUNT,
        RpcContext.request(),
        RpcContext.response());
    return goTo(SignInSetupSessions.SETUP_URL);
  }

  private static CreateAccountResponse goTo(String location) {
    return CreateAccountResponse.newBuilder().setLocation(location).build();
  }

  private static CreateAccountResponse badLink() {
    return CreateAccountResponse.newBuilder()
        .setBadLink(BadRegistrationLink.getDefaultInstance())
        .build();
  }

  private static String detailsUrl(PendingRegistration begun) {
    return UriComponentsBuilder.fromPath("/register")
        .queryParam("token", begun.token())
        .encode()
        .toUriString();
  }

  /** The registration this browser has begun, if it can still be finished. */
  private Optional<PendingRegistration> begun() {
    var begun = idInSession().flatMap(this.registration::find);
    if (begun.isEmpty()) forgetId();
    return begun;
  }

  private static Optional<String> idInSession() {
    var session = RpcContext.request().getSession(false);
    return session != null && session.getAttribute(ID_IN_SESSION) instanceof String id
        ? Optional.of(id)
        : Optional.empty();
  }

  private static void forgetId() {
    var session = RpcContext.request().getSession(false);
    if (session != null) session.removeAttribute(ID_IN_SESSION);
  }
}
