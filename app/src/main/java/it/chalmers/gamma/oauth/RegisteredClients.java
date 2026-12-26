package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.clients.Client;
import it.chalmers.gamma.clients.ClientId;
import it.chalmers.gamma.clients.ClientRepository;
import it.chalmers.gamma.clients.Scope;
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

/** Shows the clients of Gamma to Spring, and what every client can do. */
@Component
class RegisteredClients implements RegisteredClientRepository {

  static final List<AuthorizationGrantType> GRANT_TYPES =
      List.of(AuthorizationGrantType.AUTHORIZATION_CODE);

  static final List<ClientAuthenticationMethod> AUTHENTICATION_METHODS =
      List.of(
          ClientAuthenticationMethod.CLIENT_SECRET_BASIC,
          ClientAuthenticationMethod.CLIENT_SECRET_POST);

  private final ClientRepository clients;

  RegisteredClients(ClientRepository clients) {
    this.clients = clients;
  }

  /** The names that clients use. Every client has the scope openid. */
  static List<String> scopes(List<Scope> scopes) {
    return Stream.concat(
            Stream.of(OidcScopes.OPENID),
            scopes.stream().map(scope -> scope.name().toLowerCase(Locale.ROOT)))
        .toList();
  }

  /** Null if there is none. */
  @Override
  public @Nullable RegisteredClient findById(String clientUid) {
    try {
      return this.clients
          .get(ClientUid.valueOf(clientUid))
          .map(RegisteredClients::registered)
          .orElse(null);
    } catch (IllegalArgumentException notAnId) {
      return null;
    }
  }

  /** Null if there is none. */
  @Override
  public @Nullable RegisteredClient findByClientId(String clientId) {
    try {
      return this.clients
          .get(new ClientId(clientId))
          .map(RegisteredClients::registered)
          .orElse(null);
    } catch (IllegalArgumentException notAnId) {
      return null;
    }
  }

  private static RegisteredClient registered(Client client) {
    return RegisteredClient.withId(client.clientUid().value().toString())
        .clientId(client.clientId().value())
        .clientSecret(client.clientSecret().value())
        .redirectUri(client.clientRedirectUrl().value())
        .authorizationGrantTypes(types -> types.addAll(GRANT_TYPES))
        .clientAuthenticationMethods(methods -> methods.addAll(AUTHENTICATION_METHODS))
        .clientName(client.prettyName().value())
        .clientSettings(
            ClientSettings.builder()
                .requireProofKey(false)
                .requireAuthorizationConsent(true)
                .build())
        .scopes(scopes -> scopes.addAll(scopes(client.scopes())))
        .build();
  }

  /** Spring only does this to hash a secret again when the stored hash is too weak. None is. */
  @Override
  public void save(RegisteredClient client) {
    throw new UnsupportedOperationException("Clients are made on the pages of Gamma.");
  }
}
