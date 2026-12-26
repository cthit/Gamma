package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.SuperGroupTypes;
import it.chalmers.gamma.groups.Yearbook;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.NewPerson;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.people.PersonRules;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.Who;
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
import it.chalmers.gamma.signin.SignInSettings;
import it.chalmers.gamma.signin.methods.AdminRecovery;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class PeopleRpc implements PeopleServiceRpc {

  private final Accounts accounts;
  private final People people;
  private final GdprTraining gdprTraining;
  private final SignInSettings signInSettings;
  private final AdminRecovery adminRecovery;
  private final Yearbook yearbook;

  PeopleRpc(
      Accounts accounts,
      People people,
      GdprTraining gdprTraining,
      SignInSettings signInSettings,
      AdminRecovery adminRecovery,
      Yearbook yearbook) {
    this.accounts = accounts;
    this.people = people;
    this.gdprTraining = gdprTraining;
    this.signInSettings = signInSettings;
    this.adminRecovery = adminRecovery;
    this.yearbook = yearbook;
  }

  @Override
  @Allow(Who.MEMBER)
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
  @Allow(Who.MEMBER)
  public GetPersonResponse getPerson(GetPersonRequest request) {
    UUID id = Person.id(request.getId()).value();
    PublicProfile user = this.yearbook.person(id).orElseThrow(Person::notFound);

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
  @Allow(Who.ADMIN)
  public GetUserAccountResponse getUserAccount(GetUserAccountRequest request) {
    var user = this.people.get(Person.id(request.getId()));
    var signInMethods = this.signInSettings.forUser(user.id());
    return GetUserAccountResponse.newBuilder()
        .setId(user.id().value().toString())
        .setName(user.fullName())
        .setCid(user.cid().value())
        .setAcceptanceYear(user.acceptanceYear())
        .setEmail(user.email().value())
        .setGdprTrained(this.gdprTraining.has(user.id()))
        .setLocked(user.locked())
        .setSelf(Caller.isMe(user.id()))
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
  @Allow(Who.RECENT_ADMIN)
  public GetUserForEditResponse getUserForEdit(GetUserForEditRequest request) {
    var user = this.people.get(Person.id(request.getId()));
    return GetUserForEditResponse.newBuilder()
        .setNick(user.profile().nick())
        .setFirstName(user.profile().firstName())
        .setLastName(user.profile().lastName())
        .setEmail(user.email().value())
        .setAcceptanceYear(user.acceptanceYear())
        .setLanguage(user.profile().language().name())
        .build();
  }

  @Override
  @Allow(Who.ADMIN)
  public CreateUserResponse createUser(CreateUserRequest request) {
    new FieldErrors()
        .check("firstName", PersonRules.NAME, request.getFirstName())
        .check("lastName", PersonRules.NAME, request.getLastName())
        .check("nick", PersonRules.NAME, request.getNick())
        .check("cid", Cid.RULE, request.getCid())
        .check("email", Email.RULE, request.getEmail())
        .check("password", NewPassword.RULE, request.getPassword())
        .check(
            "acceptanceYear",
            PersonRules.ACCEPTANCE_YEAR,
            String.valueOf(request.getAcceptanceYear()))
        .check("language", PersonRules.LANGUAGE, request.getLanguage())
        .throwIfAny();
    var id = UserId.generate();
    this.accounts.create(
        new NewPerson(
            id,
            new Cid(request.getCid()),
            new Person.Profile(
                request.getNick(),
                request.getFirstName(),
                request.getLastName(),
                Language.orNull(request.getLanguage())),
            request.getAcceptanceYear(),
            new Email(request.getEmail())),
        new NewPassword(request.getPassword()));
    return CreateUserResponse.newBuilder().setId(id.value().toString()).build();
  }

  @Override
  @Allow(Who.RECENT_ADMIN)
  public UpdateUserResponse updateUser(UpdateUserRequest request) {
    var id = Person.id(request.getId());
    new FieldErrors()
        .check("nick", PersonRules.NAME, request.getNick())
        .check("firstName", PersonRules.NAME, request.getFirstName())
        .check("lastName", PersonRules.NAME, request.getLastName())
        .check("email", Email.RULE, request.getEmail())
        .check(
            "acceptanceYear",
            PersonRules.ACCEPTANCE_YEAR,
            String.valueOf(request.getAcceptanceYear()))
        .check("language", PersonRules.LANGUAGE, request.getLanguage())
        .throwIfAny();
    var loaded = request.getLoaded();
    this.accounts.change(
        id,
        new Accounts.Details(
            new Person.Profile(
                request.getNick(),
                request.getFirstName(),
                request.getLastName(),
                Language.orNull(request.getLanguage())),
            request.getEmail(),
            request.getAcceptanceYear()),
        request.hasLoaded()
            ? Optional.of(
                new Accounts.Details(
                    new Person.Profile(
                        loaded.getNick(),
                        loaded.getFirstName(),
                        loaded.getLastName(),
                        Language.orNull(loaded.getLanguage())),
                    loaded.getEmail(),
                    loaded.getAcceptanceYear()))
            : Optional.empty());
    return UpdateUserResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public SetUserLockedResponse setUserLocked(SetUserLockedRequest request) {
    this.accounts.setLocked(Person.id(request.getId()), request.getLocked());
    return SetUserLockedResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public DeleteUserResponse deleteUser(DeleteUserRequest request) {
    this.accounts.delete(Person.id(request.getId()));
    return DeleteUserResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.RECENT_ADMIN)
  public ResetSignInResponse resetSignIn(ResetSignInRequest request) {
    var id = Person.id(request.getId());
    var response = RpcContext.response();
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Referrer-Policy", "no-referrer");
    return ResetSignInResponse.newBuilder()
        .setRecoveryLink(this.adminRecovery.issueLink(id))
        .build();
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
