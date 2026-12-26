package it.chalmers.gamma.startup;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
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

/** What version 18 gave clients for people, and how it kept that in Redis. */
final class OldGrants {

  record Client(UUID uid, String clientId) {}

  static final Duration LIFETIME = Duration.ofMinutes(5);
  private static final Set<String> SCOPES = Set.of("openid", "profile", "email");

  /** The key that version 18 signed with, which the operator keeps for the new version. */
  private static final KeyPair KEY = key();

  private final StringRedisTemplate redis;

  OldGrants(StringRedisTemplate redis) {
    this.redis = redis;
  }

  private static KeyPair key() {
    try {
      var generator = KeyPairGenerator.getInstance("RSA");
      generator.initialize(2048);
      return generator.generateKeyPair();
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  static String signingKey() {
    return "-----BEGIN PRIVATE KEY-----\n%s\n-----END PRIVATE KEY-----"
        .formatted(Base64.getMimeEncoder().encodeToString(KEY.getPrivate().getEncoded()));
  }

  /** Someone who is asked on the consent page. They signed in with a password and a mailed code. */
  static OAuth2Authorization question(UUID person, Client client) {
    var factors =
        List.of(
            FactorGrantedAuthority.fromAuthority("FACTOR_PASSWORD"),
            FactorGrantedAuthority.fromAuthority("FACTOR_EMAIL"));
    var signIn =
        UsernamePasswordAuthenticationToken.authenticated(
            new User(person.toString(), "", factors), null, factors);
    var registered =
        RegisteredClient.withId(client.uid().toString())
            .clientId(client.clientId())
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("https://example.org/callback")
            .build();
    var request =
        OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri("http://localhost:8081/oauth2/authorize")
            .redirectUri("https://example.org/callback")
            .clientId(client.clientId())
            .scopes(SCOPES)
            .state("state-of-the-app")
            .build();
    return OAuth2Authorization.withRegisteredClient(registered)
        .principalName(person.toString())
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .attribute(Principal.class.getName(), signIn)
        .attribute(OAuth2AuthorizationRequest.class.getName(), request)
        .attribute("state", UUID.randomUUID().toString())
        .build();
  }

  static String state(OAuth2Authorization question) {
    return question.getAttribute("state");
  }

  /** Someone who approved, before the client used the code. */
  static OAuth2Authorization code(UUID person, Client client) {
    var now = Instant.now();
    return OAuth2Authorization.from(question(person, client))
        .authorizedScopes(SCOPES)
        .attributes(attributes -> attributes.remove("state"))
        .token(new OAuth2AuthorizationCode(UUID.randomUUID().toString(), now, now.plus(LIFETIME)))
        .build();
  }

  static String codeOf(OAuth2Authorization grant) {
    return grant.getToken(OAuth2AuthorizationCode.class).getToken().getTokenValue();
  }

  /** A client that used the code. */
  static OAuth2Authorization tokens(UUID person, Client client) {
    var now = Instant.now();
    var end = now.plus(LIFETIME);
    var claims =
        Map.<String, Object>of(
            "sub", person.toString(), "aud", List.of(client.clientId()), "iat", now, "exp", end);
    var code = code(person, client);
    return OAuth2Authorization.from(code)
        .token(
            code.getToken(OAuth2AuthorizationCode.class).getToken(),
            metadata -> metadata.put(OAuth2Authorization.Token.INVALIDATED_METADATA_NAME, true))
        .token(
            new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, signed(person, client, end), now, end, SCOPES),
            metadata -> metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, claims))
        .token(
            new OidcIdToken(UUID.randomUUID().toString(), now, end, claims),
            metadata -> metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, claims))
        .build();
  }

  private static String signed(UUID person, Client client, Instant end) {
    var token =
        new SignedJWT(
            new JWSHeader(JWSAlgorithm.RS256),
            new JWTClaimsSet.Builder()
                .subject(person.toString())
                .audience(client.clientId())
                .claim("scope", SCOPES)
                .expirationTime(Date.from(end))
                .build());
    try {
      token.sign(new RSASSASigner(KEY.getPrivate()));
    } catch (JOSEException error) {
      throw new IllegalStateException(error);
    }
    return token.serialize();
  }

  static String accessToken(OAuth2Authorization grant) {
    return grant.getAccessToken().getToken().getTokenValue();
  }

  static String idToken(OAuth2Authorization grant) {
    return grant.getToken(OidcIdToken.class).getToken().getTokenValue();
  }

  void put(OAuth2Authorization grant) {
    put(grant.getId(), grant);
  }

  /** With an id that need not be the one inside. */
  void put(String id, OAuth2Authorization grant) {
    String key = "gamma-authorization:" + id;
    this.redis
        .opsForHash()
        .putAll(
            key,
            Map.of(
                "_class",
                "it.chalmers.gamma.adapter.secondary.redis.oauth2.AuthorizationValue",
                "id",
                id,
                "authorization",
                serialize(grant)));
    this.redis.expire(key, LIFETIME);
    this.redis.opsForSet().add("gamma-authorization", id);
    if (state(grant) != null) putToken("state:" + state(grant), id);
    if (grant.getToken(OAuth2AuthorizationCode.class) != null)
      putToken("code:" + codeOf(grant), id);
    if (grant.getAccessToken() != null) putToken("access_token:" + accessToken(grant), id);
    if (grant.getToken(OidcIdToken.class) != null) putToken("oidc:" + idToken(grant), id);
  }

  private void putToken(String token, String grantId) {
    this.redis.opsForSet().add("rawToken", token);
    this.redis.opsForHash().put("rawToken:" + token, "authorizationKey", grantId);
  }

  private static String serialize(OAuth2Authorization grant) {
    var bytes = new ByteArrayOutputStream();
    try (var objects = new ObjectOutputStream(bytes)) {
      objects.writeObject(grant);
    } catch (IOException error) {
      throw new IllegalStateException(error);
    }
    return Base64.getEncoder().encodeToString(bytes.toByteArray());
  }
}
