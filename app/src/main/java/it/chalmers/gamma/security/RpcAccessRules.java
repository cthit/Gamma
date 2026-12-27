package it.chalmers.gamma.security;

import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import it.chalmers.gamma.security.signin.AdminOnly;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

final class RpcAccessRules {

  private RpcAccessRules() {}

  static void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    signInPages(authorize, signIn);
    signInMethods(authorize, signIn);
    me(authorize, signIn);
    groups(authorize, signIn);
    people(authorize, signIn);
    clients(authorize, signIn);
    admin(authorize, signIn);
  }

  static String service(String service) {
    return RpcDispatcher.PATH + "gamma.web.v1." + service + "/*";
  }

  static String method(String service, String method) {
    return RpcDispatcher.PATH + "gamma.web.v1." + service + "/" + method;
  }

  private static void signInPages(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        .requestMatchers(HttpMethod.POST, method("SignInStepService", "GetEmailCodeStep"))
        .access(signIn.signingInWithEmail())
        .requestMatchers(HttpMethod.POST, method("SignInStepService", "GetConfirmStep"))
        .access(signIn.signingIn())
        .requestMatchers(HttpMethod.POST, service("RegistrationService"))
        .anonymous()
        .requestMatchers(HttpMethod.POST, service("PasswordResetService"))
        .anonymous()
        .requestMatchers(HttpMethod.POST, service("AdminRecoveryService"))
        .anonymous()
        .requestMatchers(HttpMethod.POST, service("ConsentService"))
        .access(signIn.signedIn());
  }

  private static void signInMethods(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        .requestMatchers(HttpMethod.POST, service("SignInMethodsService"))
        .access(signIn.recentlySignedIn())
        .requestMatchers(HttpMethod.POST, service("SignInSetupService"))
        .access(signIn.settingUpSignIn());
  }

  private static void me(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        .requestMatchers(
            method("MeService", "PrepareChangePassword"), method("MeService", "ChangePassword"))
        .access(signIn.recentlySignedIn());
    authorize
        .requestMatchers(
            method("MeService", "PrepareEmailChange"),
            method("MeService", "RequestEmailChange"),
            service("AccountDeletionService"))
        .access(signIn.recentlySignedInIfPasswordless());
    authorize
        .requestMatchers(
            method("MeService", "GetMe"),
            method("MeService", "UpdateMe"),
            method("MeService", "SetAvatar"),
            method("MeService", "RemoveAvatar"),
            method("MeService", "GetEmailChange"),
            method("MeService", "ConfirmEmailChange"),
            service("AcceptedClientsService"))
        .access(signIn.signedIn());
  }

  private static void groups(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        .requestMatchers(GROUPS_ADMIN_METHODS.toArray(String[]::new))
        .access(AdminOnly.of(signIn.signedIn()))
        .requestMatchers(GROUPS_MEMBER_METHODS.toArray(String[]::new))
        .access(signIn.signedIn());
  }

  static final List<String> GROUPS_ADMIN_METHODS =
      List.of(
          method("GroupsService", "GetGroupFormOptions"),
          method("GroupsService", "SuggestNextGroup"),
          method("GroupsService", "CreateGroup"),
          method("GroupsService", "UpdateGroup"),
          method("GroupsService", "DeleteGroup"),
          method("SuperGroupsService", "ListAlumniLinks"),
          method("SuperGroupsService", "ReviewAlumniSuggestion"),
          method("SuperGroupsService", "CreateSuperGroup"),
          method("SuperGroupsService", "UpdateSuperGroup"),
          method("SuperGroupsService", "DeleteSuperGroup"),
          service("SuperGroupTypesService"));

  static final List<String> GROUPS_MEMBER_METHODS =
      List.of(
          method("GroupsService", "GetGroupsOverview"),
          method("GroupsService", "GetGroup"),
          method("GroupsService", "UpdateMyPostNames"),
          method("GroupsService", "SetGroupImage"),
          method("GroupsService", "RemoveGroupImage"),
          method("SuperGroupsService", "GetSuperGroup"));

  private static void people(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        .requestMatchers(PEOPLE_RECENT_ADMIN_METHODS.toArray(String[]::new))
        .access(AdminOnly.of(signIn.recentlySignedIn()))
        .requestMatchers(PEOPLE_ADMIN_METHODS.toArray(String[]::new))
        .access(AdminOnly.of(signIn.signedIn()))
        .requestMatchers(PEOPLE_MEMBER_METHODS.toArray(String[]::new))
        .access(signIn.signedIn());
  }

  static final List<String> PEOPLE_RECENT_ADMIN_METHODS =
      List.of(
          method("PeopleService", "GetUserForEdit"),
          method("PeopleService", "UpdateUser"),
          method("PeopleService", "ResetSignIn"));

  static final List<String> PEOPLE_ADMIN_METHODS =
      List.of(
          method("PeopleService", "GetUserAccount"),
          method("PeopleService", "CreateUser"),
          method("PeopleService", "SetUserLocked"),
          method("PeopleService", "DeleteUser"),
          method("PostService", "CreatePost"),
          method("PostService", "UpdatePost"),
          method("PostService", "DeletePost"),
          method("PostService", "SetPostOrder"));

  static final List<String> PEOPLE_MEMBER_METHODS =
      List.of(service("PeopleService"), service("PostService"), service("SearchService"));

  private static void clients(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        .requestMatchers(HttpMethod.POST, CLIENTS_ADMIN_METHODS.toArray(String[]::new))
        .access(AdminOnly.of(signIn.signedIn()))
        .requestMatchers(HttpMethod.POST, CLIENTS_MEMBER_METHODS.toArray(String[]::new))
        .access(signIn.signedIn());
  }

  static final List<String> CLIENTS_ADMIN_METHODS =
      List.of(
          method("ClientsService", "ListOfficialClients"),
          method("ClientsService", "ListUserClients"),
          method("ClientsService", "CreateOfficialClient"),
          method("ApiKeysService", "ListApiKeys"),
          method("ApiKeysService", "ListApiKeyTypes"),
          method("ApiKeysService", "GetApiKeyFormOptions"),
          method("ApiKeysService", "CreateApiKey"),
          method("ApiKeysService", "DeleteApiKey"),
          method("ApiKeysService", "SetApiKeyScopes"),
          method("ApiKeysService", "SetApiKeyInfoSettings"),
          method("ApiKeysService", "SetApiKeyAccountScaffoldSettings"),
          method("ApiKeysService", "SetApiKeyDirectorySettings"),
          method("ApiKeysService", "SetApiKeyProvisionSettings"));

  static final List<String> CLIENTS_MEMBER_METHODS =
      List.of(service("ClientsService"), service("ApiKeysService"));

  private static void admin(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        .requestMatchers(ADMIN_RECENT_METHODS.toArray(String[]::new))
        .access(AdminOnly.of(signIn.recentlySignedIn()))
        .requestMatchers(ADMIN_METHODS.toArray(String[]::new))
        .access(AdminOnly.of(signIn.signedIn()));
  }

  static final List<String> ADMIN_RECENT_METHODS = List.of(service("AdminService"));

  static final List<String> ADMIN_METHODS =
      List.of(
          service("ActivationCodeService"),
          service("GdprTrainingService"),
          service("DataDeletionService"),
          service("AllowListService"),
          service("ThrottlingService"));
}
