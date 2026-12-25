package it.chalmers.gamma.oauth;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.MasterSecret;
import it.chalmers.gamma.testing.PostgresTest;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.transaction.support.TransactionTemplate;

abstract class AuthorizationFixture extends PostgresTest {
  protected final MasterSecret secret = new MasterSecret(new byte[MasterSecret.BYTES]);
  protected JdbcAuthorizations store;
  protected TransactionTemplate transactions;
  protected ClientUid client;

  @BeforeEach
  void setUp() {
    store = new JdbcAuthorizations(db, secret);
    transactions = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    client = client("Official", null);
  }

  protected OAuth2Authorization.Builder pending(UserId owner, ClientUid client) {
    var registered =
        RegisteredClient.withId(client.value().toString())
            .clientId(
                client
                    .value()
                    .toString()
                    .replace("-", "")
                    .substring(0, 30)
                    .toUpperCase(java.util.Locale.ROOT))
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("https://example.org/callback")
            .build();
    var name = owner.value().toString();
    var principal =
        UsernamePasswordAuthenticationToken.authenticated(
            new User(name, "", List.of()), null, List.of());
    return OAuth2Authorization.withRegisteredClient(registered)
        .principalName(name)
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .authorizedScopes(Set.of("profile"))
        .attribute(Principal.class.getName(), principal)
        .attribute("state", UUID.randomUUID().toString());
  }

  protected OAuth2Authorization code(UserId owner, ClientUid client) {
    var now = Instant.now();
    return pending(owner, client)
        .token(new OAuth2AuthorizationCode(UUID.randomUUID().toString(), now, now.plusSeconds(60)))
        .build();
  }

  protected OAuth2Authorization exchanged(OAuth2Authorization grant) {
    var now = Instant.now();
    return OAuth2Authorization.from(grant)
        .accessToken(
            new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                UUID.randomUUID().toString(),
                now,
                now.plusSeconds(3600)))
        .build();
  }

  protected OAuth2Authorization issue(UserId owner, ClientUid client) {
    var grant = code(owner, client);
    assertTrue(store.save(grant));
    return store.findById(grant.getId()).orElseThrow();
  }

  protected OAuth2Authorization oidc(UserId owner, ClientUid client) {
    return oidc(owner, client, "alice@example.org");
  }

  protected OAuth2Authorization oidc(UserId owner, ClientUid client, String email) {
    Instant now = Instant.now();
    String subject = owner.value().toString();
    var factors =
        List.of(
            FactorGrantedAuthority.fromAuthority(FactorGrantedAuthority.PASSWORD_AUTHORITY),
            FactorGrantedAuthority.fromAuthority("FACTOR_EMAIL"));
    var principal =
        UsernamePasswordAuthenticationToken.authenticated(
            new User(subject, "", factors), null, factors);
    var scopes = Set.of("openid", "profile", "email");
    var authorization =
        OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri("https://gamma.example.org/oauth2/authorize")
            .redirectUri("https://example.org/callback")
            .clientId(
                client
                    .value()
                    .toString()
                    .replace("-", "")
                    .substring(0, 30)
                    .toUpperCase(Locale.ROOT))
            .scopes(scopes)
            .state(UUID.randomUUID().toString())
            .additionalParameters(
                Map.of(
                    "code_challenge",
                    "challenge",
                    "code_challenge_method",
                    "S256",
                    "nonce",
                    "nonce"))
            .build();
    var idClaims =
        Map.<String, Object>of(
            "iss",
            "https://gamma.example.org",
            "aud",
            List.of(authorization.getClientId()),
            "sub",
            subject,
            "iat",
            now,
            "exp",
            now.plusSeconds(1800),
            "nonce",
            "nonce",
            "email",
            email,
            "auth_time",
            now);
    var oidc = new OidcIdToken(UUID.randomUUID().toString(), now, now.plusSeconds(1800), idClaims);
    var code = new OAuth2AuthorizationCode(UUID.randomUUID().toString(), now, now.plusSeconds(60));
    var access =
        new OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER,
            UUID.randomUUID().toString(),
            now,
            now.plusSeconds(1800),
            scopes);
    return pending(owner, client)
        .authorizedScopes(scopes)
        .attributes(attributes -> attributes.remove("state"))
        .attribute(Principal.class.getName(), principal)
        .attribute(OAuth2AuthorizationRequest.class.getName(), authorization)
        .token(
            code,
            metadata -> metadata.put(OAuth2Authorization.Token.INVALIDATED_METADATA_NAME, true))
        .token(
            access,
            metadata ->
                metadata.put(
                    OAuth2Authorization.Token.CLAIMS_METADATA_NAME,
                    Map.of("sub", subject, "scope", scopes)))
        .token(
            oidc,
            metadata -> metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, idClaims))
        .build();
  }
}
