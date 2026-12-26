package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.clients.Client;
import it.chalmers.gamma.clients.Clients;
import it.chalmers.gamma.clients.Scope;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.stereotype.Component;

@Component
class RegisteredClients implements RegisteredClientRepository {

  static final List<AuthorizationGrantType> GRANT_TYPES =
      List.of(AuthorizationGrantType.AUTHORIZATION_CODE);

  static final List<ClientAuthenticationMethod> AUTHENTICATION_METHODS =
      List.of(
          ClientAuthenticationMethod.CLIENT_SECRET_BASIC,
          ClientAuthenticationMethod.CLIENT_SECRET_POST);

  private final Clients clients;

  RegisteredClients(Clients clients) {
    this.clients = clients;
  }

  static List<String> scopes(Collection<Scope> scopes) {
    return Stream.concat(
            Stream.of(OidcScopes.OPENID),
            scopes.stream().map(scope -> scope.name().toLowerCase(Locale.ROOT)))
        .toList();
  }

  @Override
  public @Nullable RegisteredClient findById(String clientUid) {
    try {
      return this.clients
          .find(ClientUid.valueOf(clientUid))
          .map(RegisteredClients::registered)
          .orElse(null);
    } catch (IllegalArgumentException notAnIdOrBadRedirectUrl) {
      return null;
    }
  }

  @Override
  public @Nullable RegisteredClient findByClientId(String clientId) {
    try {
      return this.clients.find(clientId).map(RegisteredClients::registered).orElse(null);
    } catch (IllegalArgumentException badRedirectUrl) {
      return null;
    }
  }

  private static RegisteredClient registered(Client client) {
    return RegisteredClient.withId(client.uid().value().toString())
        .clientId(client.clientId())
        .clientSecret(client.secretHash())
        .redirectUri(client.redirectUrl())
        .authorizationGrantTypes(types -> types.addAll(GRANT_TYPES))
        .clientAuthenticationMethods(methods -> methods.addAll(AUTHENTICATION_METHODS))
        .clientName(client.name())
        .clientSettings(
            ClientSettings.builder()
                .requireProofKey(false)
                .requireAuthorizationConsent(true)
                .build())
        .scopes(scopes -> scopes.addAll(scopes(client.scopes())))
        .build();
  }

  @Override
  public void save(RegisteredClient client) {
    throw new UnsupportedOperationException("Clients are made on the pages of Gamma.");
  }
}
