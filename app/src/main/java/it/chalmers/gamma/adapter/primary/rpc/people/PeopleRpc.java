package it.chalmers.gamma.adapter.primary.rpc.people;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.rpc.directory.SuperGroupTypes;
import it.chalmers.gamma.app.common.Email.EmailValidator;
import it.chalmers.gamma.app.common.UUIDValidator;
import it.chalmers.gamma.app.directory.Yearbook;
import it.chalmers.gamma.app.signin.AdminRecovery;
import it.chalmers.gamma.app.signin.SignInSettings;
import it.chalmers.gamma.app.user.AdminProfile;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.UserAdministration;
import it.chalmers.gamma.app.user.UserGdprTrainingFacade;
import it.chalmers.gamma.app.user.UserProfiles;
import it.chalmers.gamma.app.user.domain.AcceptanceYear.AcceptanceYearValidator;
import it.chalmers.gamma.app.user.domain.Cid.CidValidator;
import it.chalmers.gamma.app.user.domain.FirstName.FirstNameValidator;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName.LastNameValidator;
import it.chalmers.gamma.app.user.domain.Nick.NickValidator;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword.UnencryptedPasswordValidator;
import it.chalmers.gamma.app.validation.ValidationHelper;
import it.chalmers.gamma.app.validation.ValidationResult;
import it.chalmers.gamma.rpc.v1.AccountSignInMethods;
import it.chalmers.gamma.rpc.v1.CreateUserRequest;
import it.chalmers.gamma.rpc.v1.CreateUserResponse;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserResponse;
import it.chalmers.gamma.rpc.v1.GetPersonRequest;
import it.chalmers.gamma.rpc.v1.GetPersonResponse;
import it.chalmers.gamma.rpc.v1.GetUserAccountRequest;
import it.chalmers.gamma.rpc.v1.GetUserAccountResponse;
import it.chalmers.gamma.rpc.v1.GetUserForEditRequest;
import it.chalmers.gamma.rpc.v1.GetUserForEditResponse;
import it.chalmers.gamma.rpc.v1.ListPeopleRequest;
import it.chalmers.gamma.rpc.v1.ListPeopleResponse;
import it.chalmers.gamma.rpc.v1.ListedPerson;
import it.chalmers.gamma.rpc.v1.LoadedUser;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PersonMate;
import it.chalmers.gamma.rpc.v1.PersonMembership;
import it.chalmers.gamma.rpc.v1.PersonSuperGroup;
import it.chalmers.gamma.rpc.v1.ResetSignInRequest;
import it.chalmers.gamma.rpc.v1.ResetSignInResponse;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.rpc.v1.SetUserLockedResponse;
import it.chalmers.gamma.rpc.v1.UpdateUserRequest;
import it.chalmers.gamma.rpc.v1.UpdateUserResponse;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class PeopleRpc implements PeopleServiceRpc {

  static final String LOCK_YOURSELF = "You cannot lock your own account";
  static final String RESET_ADMIN =
      "Remove this user's admin rights first, recover their account, and give the rights back once"
          + " they have set up a new passkey.";
  static final String RESET_LOCKED = "Unlock this user before resetting how they sign in.";
  static final String RESET_YOURSELF = "Admins can't reset how they sign in themselves.";
  static final String CHOOSE_LANGUAGE = "Choose Swedish or English";

  private final UserAdministration administration;
  private final UserProfiles profiles;
  private final UserGdprTrainingFacade userGdprTrainingFacade;
  private final SignInSettings signInSettings;
  private final AdminRecovery adminRecovery;
  private final Yearbook yearbook;

  public PeopleRpc(
      UserAdministration administration,
      UserProfiles profiles,
      UserGdprTrainingFacade userGdprTrainingFacade,
      SignInSettings signInSettings,
      AdminRecovery adminRecovery,
      Yearbook yearbook) {
    this.administration = administration;
    this.profiles = profiles;
    this.userGdprTrainingFacade = userGdprTrainingFacade;
    this.signInSettings = signInSettings;
    this.adminRecovery = adminRecovery;
    this.yearbook = yearbook;
  }

  @Override
  public ListPeopleResponse listPeople(ListPeopleRequest request) {
    ListPeopleResponse.Builder response = ListPeopleResponse.newBuilder();
    for (Yearbook.Person person : this.yearbook.people()) {
      PublicProfile user = person.user();
      response.addPeople(
          ListedPerson.newBuilder()
              .setId(user.id().toString())
              .setNick(user.nick())
              .setAvatarVersion(user.avatarVersion())
              .setFirstName(user.firstName())
              .setLastName(user.lastName())
              .setCid(user.cid())
              .addAllCurrentSuperGroups(
                  person.currentSuperGroups().stream()
                      .map(superGroup ->
                          PersonSuperGroup.newBuilder()
                              .setId(superGroup.id().toString())
                              .setName(superGroup.prettyName())
                              .build())
                      .toList()));
    }
    return response.build();
  }

  @Override
  public GetPersonResponse getPerson(GetPersonRequest request) {
    UUID id = userId(request.getId());
    PublicProfile user = this.yearbook.person(id).orElseThrow(PeopleRpc::userNotFound);

    Yearbook.History history = this.yearbook.history(id);
    return GetPersonResponse.newBuilder()
        .setId(user.id().toString())
        .setNick(user.nick())
        .setFirstName(user.firstName())
        .setLastName(user.lastName())
        .setCid(user.cid())
        .setAvatarVersion(user.avatarVersion())
        .addAllMemberships(
            history.memberships().stream()
                .map(membership ->
                    PersonMembership.newBuilder()
                        .setGroupId(membership.group().id().toString())
                        .setGroupName(membership.group().prettyName())
                        .setGroupBannerVersion(nullToEmpty(membership.group().bannerVersion()))
                        .setSuperGroupId(membership.group().superGroup().id().toString())
                        .setAlumni(SuperGroupTypes.isAlumni(membership.group().superGroup().type()))
                        .setPostId(membership.member().post().id().toString())
                        .setPostName(membership.member().post().enName())
                        .setUnofficialPostName(
                            nullToEmpty(membership.member().unofficialPostName()))
                        .build())
                .toList())
        .addAllMates(
            history.mates().stream()
                .map(mate ->
                    PersonMate.newBuilder()
                        .setUserId(mate.user().id().toString())
                        .setNick(mate.user().nick())
                        .setFirstName(mate.user().firstName())
                        .setLastName(mate.user().lastName())
                        .setAvatarVersion(mate.user().avatarVersion())
                        .setGroupId(mate.group().id().toString())
                        .setGroupName(mate.group().prettyName())
                        .setSuperGroupId(mate.group().superGroup().id().toString())
                        .build())
                .toList())
        .build();
  }

  @Override
  public GetUserAccountResponse getUserAccount(GetUserAccountRequest request) {
    UUID id = userId(request.getId());
    AdminProfile user = profiles.getExtendedAsAdmin(id).orElseThrow(PeopleRpc::userNotFound);
    var signInMethods = this.signInSettings.forUser(id);
    return GetUserAccountResponse.newBuilder()
        .setId(user.id().toString())
        .setName(user.firstName() + " '" + user.nick() + "' " + user.lastName())
        .setCid(user.cid())
        .setAcceptanceYear(user.acceptanceYear())
        .setEmail(user.email())
        .setGdprTrained(this.userGdprTrainingFacade.hasGdprTraining(id))
        .setLocked(user.locked())
        .setSelf(isSignedInUser(id))
        .setSignInMethods(
            AccountSignInMethods.newBuilder()
                .setHasPassword(signInMethods.hasPassword())
                .setPasskeys(signInMethods.passkeys().size())
                .setAuthenticatorApp(signInMethods.totpEnabled())
                .setRecoveryKey(signInMethods.hasRecoveryKey())
                .setEmailRecovery(signInMethods.emailRecovery())
                .setAdmin(signInMethods.isAdmin()))
        .build();
  }

  @Override
  public GetUserForEditResponse getUserForEdit(GetUserForEditRequest request) {
    AdminProfile user =
        profiles.getExtendedAsAdmin(userId(request.getId())).orElseThrow(PeopleRpc::userNotFound);
    return GetUserForEditResponse.newBuilder()
        .setNick(user.nick())
        .setFirstName(user.firstName())
        .setLastName(user.lastName())
        .setEmail(user.email())
        .setAcceptanceYear(user.acceptanceYear())
        .setLanguage(user.language())
        .build();
  }

  @Override
  public CreateUserResponse createUser(CreateUserRequest request) {
    new FieldErrors()
        .check("firstName", new FirstNameValidator(), request.getFirstName())
        .check("lastName", new LastNameValidator(), request.getLastName())
        .check("nick", new NickValidator(), request.getNick())
        .check("cid", new CidValidator(), request.getCid())
        .check("email", new EmailValidator(), request.getEmail())
        .check("password", new UnencryptedPasswordValidator(), request.getPassword())
        .check("acceptanceYear", new AcceptanceYearValidator(), request.getAcceptanceYear())
        .check("language", PeopleRpc::validateLanguage, request.getLanguage())
        .throwIfAny();

    try {
      UUID id =
          this.administration.createUser(
              new UserAdministration.NewUser(
                  request.getPassword(),
                  request.getNick(),
                  request.getFirstName(),
                  request.getLastName(),
                  request.getEmail(),
                  request.getAcceptanceYear(),
                  request.getCid(),
                  request.getLanguage()));
      return CreateUserResponse.newBuilder().setId(id.toString()).build();
    } catch (UserAdministration.CidNotUniqueException e) {
      throw RpcException.invalidField("cid", "Cid is already in use");
    } catch (UserAdministration.EmailNotUniqueException e) {
      throw RpcException.invalidField("email", "Email is already in use");
    } catch (IllegalArgumentException e) {
      throw new RpcException(RpcCode.INVALID_ARGUMENT, e.getMessage());
    }
  }

  @Override
  public UpdateUserResponse updateUser(UpdateUserRequest request) {
    UUID id = userId(request.getId());
    new FieldErrors()
        .check("nick", new NickValidator(), request.getNick())
        .check("firstName", new FirstNameValidator(), request.getFirstName())
        .check("lastName", new LastNameValidator(), request.getLastName())
        .check("email", new EmailValidator(), request.getEmail())
        .check("acceptanceYear", new AcceptanceYearValidator(), request.getAcceptanceYear())
        .check("language", PeopleRpc::validateLanguage, request.getLanguage())
        .throwIfAny();

    LoadedUser loaded = request.getLoaded();
    try {
      this.administration.updateUser(
          new UserAdministration.UpdateUser(
              id,
              request.getNick(),
              request.getFirstName(),
              request.getLastName(),
              request.getEmail(),
              request.getLanguage(),
              request.getAcceptanceYear(),
              request.hasLoaded()
                  ? Optional.of(
                      new UserAdministration.Details(
                          loaded.getNick(),
                          loaded.getFirstName(),
                          loaded.getLastName(),
                          loaded.getEmail(),
                          loaded.getLanguage(),
                          loaded.getAcceptanceYear()))
                  : Optional.empty()));
    } catch (UserAdministration.EmailNotUniqueException e) {
      throw RpcException.invalidField("email", "Email is already in use");
    } catch (IllegalArgumentException e) {
      throw new RpcException(RpcCode.INVALID_ARGUMENT, e.getMessage());
    }
    return UpdateUserResponse.getDefaultInstance();
  }

  @Override
  public SetUserLockedResponse setUserLocked(SetUserLockedRequest request) {
    UUID id = userId(request.getId());
    try {
      this.administration.setLocked(id, request.getLocked());
    } catch (UserAdministration.CannotLockYourselfException e) {
      throw RpcException.failedPrecondition(LOCK_YOURSELF);
    }
    return SetUserLockedResponse.getDefaultInstance();
  }

  @Override
  public DeleteUserResponse deleteUser(DeleteUserRequest request) {
    this.administration.deleteUser(userId(request.getId()));
    return DeleteUserResponse.getDefaultInstance();
  }

  @Override
  public ResetSignInResponse resetSignIn(ResetSignInRequest request) {
    UUID id = userId(request.getId());
    HttpServletResponse response = RpcContext.response();
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Referrer-Policy", "no-referrer");
    try {
      return ResetSignInResponse.newBuilder().setRecoveryLink(adminRecovery.issueLink(id)).build();
    } catch (AdminRecovery.RequiresDemotionException e) {
      throw RpcException.failedPrecondition(RESET_ADMIN);
    } catch (AdminRecovery.UserLockedException e) {
      throw RpcException.failedPrecondition(RESET_LOCKED);
    } catch (AdminRecovery.SelfRecoveryException e) {
      throw RpcException.failedPrecondition(RESET_YOURSELF);
    }
  }

  private static ValidationResult validateLanguage(String language) {
    return ValidationHelper.result(
        Arrays.stream(Language.values()).anyMatch(value -> value.name().equals(language)),
        CHOOSE_LANGUAGE);
  }

  static UUID userId(String id) {
    if (!UUIDValidator.isValidUUID(id)) {
      throw userNotFound();
    }
    return UUID.fromString(id);
  }

  private static RpcException userNotFound() {
    return RpcException.notFound("The user was not found.");
  }

  private static boolean isSignedInUser(UUID userId) {
    return AuthenticationExtractor.getAuthentication() instanceof UserAuthentication signedIn
        && signedIn.userId().value().equals(userId);
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
