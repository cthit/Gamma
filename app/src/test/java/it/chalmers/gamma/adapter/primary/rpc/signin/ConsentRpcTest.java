package it.chalmers.gamma.adapter.primary.rpc.signin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.client.ClientFacade;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.rpc.v1.Consent;
import it.chalmers.gamma.rpc.v1.ConsentClientOwner;
import it.chalmers.gamma.rpc.v1.GetConsentRequest;
import it.chalmers.gamma.rpc.v1.GetConsentResponse;
import it.chalmers.gamma.security.oauth2.GammaRegisteredClientRepository;
import java.security.Principal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;

class ConsentRpcTest {

  private static final String USER = UUID.randomUUID().toString();
  private static final String OTHER_USER = UUID.randomUUID().toString();
  private static final String OWNER_EMAIL = "owner@example.org";

  private final RegisteredClient official = client("official-uid", "official-client", true);
  private final RegisteredClient owned = client("owned-uid", "owned-client", false);
  private final RegisteredClient otherOwned =
      client("other-owned-uid", "other-owned-client", false);

  /** The authorizations, by their state, as Gamma's redis store finds them. */
  private final Map<String, OAuth2Authorization> authorizations = new HashMap<>();

  private final ConsentRpc rpc =
      new ConsentRpc(
          new RegisteredClientRepository() {
            @Override
            public void save(RegisteredClient registeredClient) {}

            @Override
            public RegisteredClient findById(String id) {
              return null;
            }

            @Override
            public RegisteredClient findByClientId(String clientId) {
              return List.of(official, owned, otherOwned).stream()
                  .filter(client -> client.getClientId().equals(clientId))
                  .findFirst()
                  .orElse(null);
            }
          },
          new OAuth2AuthorizationService() {
            @Override
            public void save(OAuth2Authorization authorization) {}

            @Override
            public void remove(OAuth2Authorization authorization) {}

            @Override
            public OAuth2Authorization findById(String id) {
              return null;
            }

            @Override
            public OAuth2Authorization findByToken(String token, OAuth2TokenType tokenType) {
              assertEquals(OAuth2ParameterNames.STATE, tokenType.getValue());
              return authorizations.get(token);
            }
          },
          new ClientFacade(null, null, null, null, null) {
            @Override
            public boolean isClientOwnerLocked(String clientId) {
              return false;
            }

            @Override
            public Optional<UserFacade.UserDTO> getClientOwner(String clientId) {
              return Optional.of(
                  new UserFacade.UserDTO(
                      "mscott", "Boss", "Michael", "Scott", UUID.randomUUID(), 2001, "version"));
            }

            @Override
            public Optional<String> getClientOwnerEmail(String clientId) {
              return Optional.of(OWNER_EMAIL);
            }
          });

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void eachMissingParameterIsAnIssue() {
    assertEquals("Client id missing", issue(GetConsentRequest.newBuilder()));
    assertEquals("Client scopes missing", issue(GetConsentRequest.newBuilder().setClientId("x")));
    assertEquals(
        "Client state missing",
        issue(GetConsentRequest.newBuilder().setClientId("x").setScope("openid")));
  }

  @Test
  void anUnknownClientOrOtherScopesAreIssues() {
    assertEquals("Client not found", issue(request("unknown", "state")));
    assertEquals(
        "Mismatch scopes for client",
        issue(
            GetConsentRequest.newBuilder()
                .setClientId("official-client")
                .setScope("openid email")
                .setState("state")));
  }

  @Test
  void anOfficialClientIsAuthorizedWithTheScopesAskedFor() {
    GetConsentResponse response =
        this.rpc.getConsent(
            GetConsentRequest.newBuilder()
                .setClientId("official-client")
                .setScope("profile openid email")
                .setState("state")
                .build());

    assertTrue(response.hasConsent());
    Consent consent = response.getConsent();
    assertEquals("Official", consent.getClientName());
    assertEquals(List.of("profile", "openid", "email"), consent.getScopesList());
    assertTrue(consent.getEmailScope());
    assertFalse(consent.hasOwner());
  }

  @Test
  void theOwnerEmailIsShownForAPendingAuthorizationOfTheClientByTheUser() {
    signIn(USER);
    pending("pending", owned, USER);

    ConsentClientOwner owner = owner(request("owned-client", "pending"));

    assertEquals("Michael 'Boss' Scott", owner.getName());
    assertEquals(OWNER_EMAIL, owner.getEmail());
    assertEquals("mailto:" + OWNER_EMAIL, owner.getMailto());
  }

  @Test
  void theOwnerEmailIsLeftOutForAnUnknownState() {
    signIn(USER);
    pending("pending", owned, USER);

    assertNoEmail(owner(request("owned-client", "made-up")));
  }

  @Test
  void theOwnerEmailIsLeftOutForAPendingAuthorizationOfAnotherClient() {
    signIn(USER);
    pending("other-client", otherOwned, USER);

    assertNoEmail(owner(request("owned-client", "other-client")));
  }

  @Test
  void theOwnerEmailIsLeftOutForAPendingAuthorizationOfAnotherUser() {
    signIn(USER);
    pending("other-user", owned, OTHER_USER);

    assertNoEmail(owner(request("owned-client", "other-user")));
  }

  @Test
  void theOwnerEmailIsLeftOutOnceTheUserHasAnswered() {
    signIn(USER);
    OAuth2Authorization pending = pending("answered", owned, USER);
    // Gamma's store still finds the authorization by the state it had, after consent has removed
    // it.
    Instant now = Instant.now();
    this.authorizations.put(
        "answered",
        OAuth2Authorization.from(pending)
            .token(new OAuth2AuthorizationCode("code", now, now.plusSeconds(300)))
            .attributes(attributes -> attributes.remove(OAuth2ParameterNames.STATE))
            .build());

    assertNoEmail(owner(request("owned-client", "answered")));
  }

  @Test
  void theOwnerEmailIsLeftOutWhenNotSignedIn() {
    pending("pending", owned, USER);

    assertNoEmail(owner(request("owned-client", "pending")));
  }

  /** As Spring Authorization Server saves an authorization before asking for consent. */
  private OAuth2Authorization pending(String state, RegisteredClient client, String user) {
    Authentication principal = authenticated(user);
    OAuth2Authorization authorization =
        OAuth2Authorization.withRegisteredClient(client)
            .principalName(principal.getName())
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .attribute(Principal.class.getName(), principal)
            .attribute(
                OAuth2AuthorizationRequest.class.getName(),
                OAuth2AuthorizationRequest.authorizationCode()
                    .authorizationUri("http://gamma.example/oauth2/authorize")
                    .clientId(client.getClientId())
                    .redirectUri("https://client.example/callback")
                    .scopes(client.getScopes())
                    .state("client-state")
                    .build())
            .attribute(OAuth2ParameterNames.STATE, state)
            .build();
    this.authorizations.put(state, authorization);
    return authorization;
  }

  private static void signIn(String user) {
    SecurityContextHolder.getContext().setAuthentication(authenticated(user));
  }

  private static Authentication authenticated(String user) {
    return UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());
  }

  private ConsentClientOwner owner(GetConsentRequest.Builder request) {
    GetConsentResponse response = this.rpc.getConsent(request.build());
    assertTrue(response.hasConsent());
    assertTrue(response.getConsent().hasOwner());
    return response.getConsent().getOwner();
  }

  private static void assertNoEmail(ConsentClientOwner owner) {
    assertEquals("Michael 'Boss' Scott", owner.getName());
    assertFalse(owner.hasEmail());
    assertFalse(owner.hasMailto());
  }

  private String issue(GetConsentRequest.Builder request) {
    GetConsentResponse response = this.rpc.getConsent(request.build());
    assertTrue(response.hasIssue());
    return response.getIssue().getTitle();
  }

  private static GetConsentRequest.Builder request(String clientId, String state) {
    return GetConsentRequest.newBuilder()
        .setClientId(clientId)
        .setScope("openid profile email")
        .setState(state);
  }

  private static RegisteredClient client(String id, String clientId, boolean official) {
    return RegisteredClient.withId(id)
        .clientId(clientId)
        .clientName(official ? "Official" : "Owned")
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .redirectUri("https://client.example/callback")
        .scope("openid")
        .scope("profile")
        .scope("email")
        .clientSettings(
            ClientSettings.builder()
                .setting(GammaRegisteredClientRepository.IS_OFFICIAL, official)
                .build())
        .build();
  }
}
