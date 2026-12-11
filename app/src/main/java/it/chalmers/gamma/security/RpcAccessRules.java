package it.chalmers.gamma.security;

import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import it.chalmers.gamma.security.signin.AdminOnly;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

/**
 * Who may call which methods of the web interface's API, by url like any other request. A call that
 * no rule here matches needs a full sign-in (see {@link SecurityFiltersConfig}), and the facades
 * check what the signed in user may do, like they always have.
 *
 * <p>A method needs the same sign-in as the page it belongs to: for example, the methods of the
 * sign in and security page need a recent sign-in, like the page itself. The first rule that
 * matches decides.
 */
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

  /** Every method of a service, as in {@code service("SessionService")}. */
  static String service(String service) {
    return RpcDispatcher.PATH + "gamma.web.v1." + service + "/*";
  }

  /** One method of a service, as in {@code method("SessionService", "GetSession")}. */
  static String method(String service, String method) {
    return RpcDispatcher.PATH + "gamma.web.v1." + service + "/" + method;
  }

  /**
   * Signing in, registering, recovering an account and authorizing clients. The steps of signing in
   * are only for a session at that step, like their pages. Registering and recovering are only
   * without signing in, like their pages and facades.
   */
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

  /** The sign in and security page and setting up sign-in after registering or recovering. */
  private static void signInMethods(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        // Like /me/security and its steps.
        .requestMatchers(HttpMethod.POST, service("SignInMethodsService"))
        .access(signIn.recentlySignedIn())
        // Like /sign-in-setup and its steps.
        .requestMatchers(HttpMethod.POST, service("SignInSetupService"))
        .access(signIn.settingUpSignIn());
  }

  /** Home, changing your email, accepted clients and deleting your account. */
  private static void me(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    // Like the security page, changing the password needs a recent sign-in.
    authorize
        .requestMatchers(
            method("MeService", "PrepareChangePassword"), method("MeService", "ChangePassword"))
        .access(signIn.recentlySignedIn());
    // Like /delete-your-account, as does changing the email.
    authorize
        .requestMatchers(
            method("MeService", "PrepareEmailChange"),
            method("MeService", "RequestEmailChange"),
            service("AccountDeletionService"))
        .access(signIn.recentlySignedInIfPasswordless());
    // Like /, /me, /me/avatar, /groups/{id}/my-posts, /me/confirm-email and /me/accepted-clients.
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

  /** Groups, super groups, types and group images. */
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

  /**
   * Changing groups, super groups and types, and what only their forms need. The facades check that
   * the user is an admin as well.
   */
  static final List<String> GROUPS_ADMIN_METHODS =
      List.of(
          method("GroupsService", "GetGroupFormOptions"),
          method("GroupsService", "SuggestNextGroup"),
          method("GroupsService", "CreateGroup"),
          method("GroupsService", "UpdateGroup"),
          method("GroupsService", "DeleteGroup"),
          method("SuperGroupsService", "CreateSuperGroup"),
          method("SuperGroupsService", "UpdateSuperGroup"),
          method("SuperGroupsService", "DeleteSuperGroup"),
          service("SuperGroupTypesService"));

  /**
   * What everyone signed in sees of groups, their own post names, and the images of groups, which
   * the facades only let admins and the group's members change.
   */
  static final List<String> GROUPS_MEMBER_METHODS =
      List.of(
          method("GroupsService", "GetGroupsOverview"),
          method("GroupsService", "GetGroup"),
          method("GroupsService", "UpdateMyPostNames"),
          method("GroupsService", "SetGroupImage"),
          method("GroupsService", "RemoveGroupImage"),
          method("SuperGroupsService", "GetSuperGroup"));

  /**
   * People, posts and search. Like their pages, editing a user and resetting how they sign in need
   * a recent sign-in, and everything else a full one. What only admins see or do is turned away for
   * everyone else here, before anything of the call is read; the facades check it as well.
   */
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

  /** Editing a user and resetting how they sign in, which need an admin who signed in recently. */
  static final List<String> PEOPLE_RECENT_ADMIN_METHODS =
      List.of(
          method("PeopleService", "GetUserForEdit"),
          method("PeopleService", "UpdateUser"),
          method("PeopleService", "ResetSignIn"));

  /** A user's account, and changing users and posts, which only admins may. */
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

  /** What everyone signed in sees of people and posts, and search. */
  static final List<String> PEOPLE_MEMBER_METHODS =
      List.of(service("PeopleService"), service("PostService"), service("SearchService"));

  /**
   * Official clients, your clients, user clients and api keys. Like their pages, they need a full
   * sign-in, and what only admins may do needs an admin. The facades check all of it as well, and
   * that only admins and the owner of a client may see or change it and its api key.
   */
  private static void clients(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          authorize,
      SignInAuthorizationManagers signIn) {
    authorize
        // What only admins see or do is turned away for everyone else here as well.
        .requestMatchers(HttpMethod.POST, CLIENTS_ADMIN_METHODS.toArray(String[]::new))
        .access(AdminOnly.of(signIn.signedIn()))
        .requestMatchers(HttpMethod.POST, CLIENTS_MEMBER_METHODS.toArray(String[]::new))
        .access(signIn.signedIn());
  }

  /** Official and user clients, and api keys other than a client's own, which only admins may. */
  static final List<String> CLIENTS_ADMIN_METHODS =
      List.of(
          method("ClientsService", "ListOfficialClients"),
          method("ClientsService", "ListUserClients"),
          method("ClientsService", "CreateOfficialClient"),
          method("ApiKeysService", "ListApiKeys"),
          method("ApiKeysService", "ListApiKeyTypes"),
          method("ApiKeysService", "CreateApiKey"),
          method("ApiKeysService", "DeleteApiKey"),
          method("ApiKeysService", "SetApiKeyInfoSettings"),
          method("ApiKeysService", "SetApiKeyAccountScaffoldSettings"));

  /**
   * Your own clients, and a client's page and its api key, which the facades only let admins and
   * the client's owner see and change.
   */
  static final List<String> CLIENTS_MEMBER_METHODS =
      List.of(service("ClientsService"), service("ApiKeysService"));

  /**
   * Admin pages: activation codes, admins, GDPR, data deletion, allow lists and throttling. Only
   * for admins, and changing who is an admin needs a recent sign-in, like the admins page.
   */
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

  /** Who is an admin, which needs an admin who signed in recently. */
  static final List<String> ADMIN_RECENT_METHODS = List.of(service("AdminService"));

  /** The other admin pages. */
  static final List<String> ADMIN_METHODS =
      List.of(
          service("ActivationCodeService"),
          service("GdprTrainingService"),
          service("DataDeletionService"),
          service("AllowListService"),
          service("ThrottlingService"));
}
