package it.chalmers.gamma.adapter.primary.rpc.signin;

import static it.chalmers.gamma.security.oauth2.GammaRegisteredClientRepository.IS_OFFICIAL;

import it.chalmers.gamma.adapter.primary.web.MailtoLink;
import it.chalmers.gamma.app.client.ClientFacade;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.rpc.v1.Consent;
import it.chalmers.gamma.rpc.v1.ConsentClientOwner;
import it.chalmers.gamma.rpc.v1.ConsentIssue;
import it.chalmers.gamma.rpc.v1.ConsentServiceRpc;
import it.chalmers.gamma.rpc.v1.GetConsentRequest;
import it.chalmers.gamma.rpc.v1.GetConsentResponse;
import java.util.Arrays;
import java.util.List;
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
import org.springframework.stereotype.Component;

/**
 * The consent page, where a signed in user authorizes a client. Gamma's authorization endpoint
 * sends the browser there, and the decision is posted back to it.
 */
@Component
public class ConsentRpc implements ConsentServiceRpc {

  private static final OAuth2TokenType STATE = new OAuth2TokenType(OAuth2ParameterNames.STATE);

  private final RegisteredClientRepository registeredClientRepository;
  private final OAuth2AuthorizationService authorizationService;
  private final ClientFacade clientFacade;

  public ConsentRpc(
      RegisteredClientRepository registeredClientRepository,
      OAuth2AuthorizationService authorizationService,
      ClientFacade clientFacade) {
    this.registeredClientRepository = registeredClientRepository;
    this.authorizationService = authorizationService;
    this.clientFacade = clientFacade;
  }

  @Override
  public GetConsentResponse getConsent(GetConsentRequest request) {
    if (!request.hasClientId()) {
      return issue("Client id missing", "A client_id must be provided to authorize");
    }
    if (!request.hasScope()) {
      return issue("Client scopes missing", "A scope must be specified to authorize.");
    }
    if (!request.hasState()) {
      return issue("Client state missing", "A state must be specified to authorize.");
    }

    RegisteredClient client = this.registeredClientRepository.findByClientId(request.getClientId());
    if (client == null) {
      return issue("Client not found", "A client with the given client id was not found.");
    }

    String scope = request.getScope();
    List<String> scopes = Arrays.asList(scope.split(" "));
    if (!scopes.stream().sorted().toList().equals(client.getScopes().stream().sorted().toList())) {
      return issue(
          "Mismatch scopes for client",
          "There is a mismatch between registered client scopes, and the scopes specified for this authorization.");
    }

    boolean isOfficial = client.getClientSettings().getSetting(IS_OFFICIAL);
    if (!isOfficial && this.clientFacade.isClientOwnerLocked(client.getClientId())) {
      return issue(
          "Client can't be approved",
          "This client can't be approved right now, because the account of its owner is locked.");
    }

    Consent.Builder consent =
        Consent.newBuilder()
            .setClientName(client.getClientName())
            .setEmailScope(scope.contains("email"))
            .addAllScopes(scopes);

    if (!isOfficial) {
      UserFacade.UserDTO owner =
          this.clientFacade.getClientOwner(client.getClientId()).orElseThrow();
      ConsentClientOwner.Builder clientOwner =
          ConsentClientOwner.newBuilder()
              .setName("%s '%s' %s".formatted(owner.firstName(), owner.nick(), owner.lastName()));
      // Anyone signed in can ask for the consent page of any client, so only someone that is
      // authorizing the client right now is told whom to ask to erase their data.
      if (isPendingConsent(request.getState(), client)) {
        this.clientFacade
            .getClientOwnerEmail(client.getClientId())
            .ifPresent(email -> clientOwner.setEmail(email).setMailto(MailtoLink.href(email)));
      }
      consent.setOwner(clientOwner);
    }

    return GetConsentResponse.newBuilder().setConsent(consent).build();
  }

  /**
   * Whether the state is of an authorization of the client by the signed in user, that waits for
   * their consent. The authorization endpoint saves one like that, with a new state, before it
   * sends the browser here, and removes the state once the user has answered.
   */
  private boolean isPendingConsent(String state, RegisteredClient client) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()) {
      return false;
    }

    OAuth2Authorization authorization = this.authorizationService.findByToken(state, STATE);
    return authorization != null
        && client.getId().equals(authorization.getRegisteredClientId())
        && authentication.getName().equals(authorization.getPrincipalName())
        && AuthorizationGrantType.AUTHORIZATION_CODE.equals(
            authorization.getAuthorizationGrantType())
        && authorization.getAttribute(OAuth2AuthorizationRequest.class.getName()) != null
        && state.equals(authorization.getAttribute(OAuth2ParameterNames.STATE))
        && authorization.getToken(OAuth2AuthorizationCode.class) == null
        && authorization.getAccessToken() == null;
  }

  private static GetConsentResponse issue(String title, String description) {
    return GetConsentResponse.newBuilder()
        .setIssue(ConsentIssue.newBuilder().setTitle(title).setDescription(description))
        .build();
  }
}
