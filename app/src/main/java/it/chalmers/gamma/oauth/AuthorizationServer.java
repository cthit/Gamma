package it.chalmers.gamma.oauth;

import it.chalmers.gamma.clients.Scope;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationServerMetadataClaimNames;
import org.springframework.security.oauth2.server.authorization.oidc.OidcProviderMetadataClaimNames;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Gamma as a server for OAuth 2.0 and OpenID Connect, so that people can sign in to other services
 * with their account here.
 *
 * <p>Spring speaks the protocols. It uses {@link RegisteredClients}, {@link Consents} and {@link
 * Grants} to look things up and store them, and this class sets the rest that is special to Gamma.
 */
@Configuration
public class AuthorizationServer {

  private static final List<String> CLAIMS_OF_THE_TOKEN =
      List.of(
          IdTokenClaimNames.SUB,
          IdTokenClaimNames.ISS,
          IdTokenClaimNames.AUD,
          IdTokenClaimNames.EXP,
          IdTokenClaimNames.IAT,
          JwtClaimNames.JTI,
          IdTokenClaimNames.AUTH_TIME,
          IdTokenClaimNames.NONCE,
          IdTokenClaimNames.AZP,
          "sid");

  private final Grants grants;
  private final Claims claims;
  private final TransactionOperations transactions;

  AuthorizationServer(Grants grants, Claims claims, TransactionOperations transactions) {
    this.grants = grants;
    this.claims = claims;
    this.transactions = transactions;
  }

  public void configure(OAuth2AuthorizationServerConfigurer server) {
    server
        .authorizationEndpoint(authorize ->
            authorize
                .consentPage("/oauth2/consent")
                .authenticationProviders(
                    providers -> ConsentAnswers.install(providers, this.grants, this.transactions)))
        .authorizationServerMetadataEndpoint(endpoint ->
            endpoint.authorizationServerMetadataCustomizer(
                metadata -> metadata.claims(AuthorizationServer::describe)))
        .oidc(oidc ->
            oidc.providerConfigurationEndpoint(endpoint ->
                    endpoint.providerConfigurationCustomizer(
                        metadata -> metadata.claims(AuthorizationServer::describeOpenId)))
                .userInfoEndpoint(endpoint -> endpoint.userInfoMapper(this.claims::forUserInfo)));
  }

  @Bean
  AuthorizationServerSettings authorizationServerSettings() {
    return AuthorizationServerSettings.builder().oidcUserInfoEndpoint("/oauth2/userinfo").build();
  }

  @Bean
  OAuth2TokenCustomizer<JwtEncodingContext> idTokenClaims() {
    return token -> {
      if (!OidcParameterNames.ID_TOKEN.equals(token.getTokenType().getValue())) return;
      token.getClaims().claims(claims -> claims.putAll(this.claims.forIdToken(token)));
    };
  }

  /**
   * What programs can read about this server. Spring lists all that it can do. What Gamma does not
   * promise is left out, also revoking a token at {@code /oauth2/revoke}, although that works.
   */
  private static void describe(Map<String, Object> metadata) {
    metadata.put(
        OAuth2AuthorizationServerMetadataClaimNames.GRANT_TYPES_SUPPORTED,
        RegisteredClients.GRANT_TYPES.stream().map(AuthorizationGrantType::getValue).toList());
    metadata.put(
        OAuth2AuthorizationServerMetadataClaimNames.TOKEN_ENDPOINT_AUTH_METHODS_SUPPORTED,
        RegisteredClients.AUTHENTICATION_METHODS.stream()
            .map(ClientAuthenticationMethod::getValue)
            .toList());
    metadata.put(
        OAuth2AuthorizationServerMetadataClaimNames.SCOPES_SUPPORTED,
        RegisteredClients.scopes(List.of(Scope.values())));
    Stream.of(
            OAuth2AuthorizationServerMetadataClaimNames.REVOCATION_ENDPOINT,
            OAuth2AuthorizationServerMetadataClaimNames.REVOCATION_ENDPOINT_AUTH_METHODS_SUPPORTED,
            OAuth2AuthorizationServerMetadataClaimNames.INTROSPECTION_ENDPOINT,
            OAuth2AuthorizationServerMetadataClaimNames
                .INTROSPECTION_ENDPOINT_AUTH_METHODS_SUPPORTED,
            OAuth2AuthorizationServerMetadataClaimNames.TLS_CLIENT_CERTIFICATE_BOUND_ACCESS_TOKENS,
            OAuth2AuthorizationServerMetadataClaimNames.DPOP_SIGNING_ALG_VALUES_SUPPORTED)
        .forEach(metadata::remove);
  }

  private static void describeOpenId(Map<String, Object> metadata) {
    describe(metadata);
    metadata.remove(OidcProviderMetadataClaimNames.END_SESSION_ENDPOINT);
    metadata.put(
        "claims_supported",
        Stream.concat(CLAIMS_OF_THE_TOKEN.stream(), Claims.ABOUT_THE_PERSON.stream()).toList());
  }
}
