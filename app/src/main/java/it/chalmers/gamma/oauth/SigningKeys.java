package it.chalmers.gamma.oauth;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * The keys that show that a token comes from this Gamma.
 *
 * <p>Tokens are signed with one key. To replace it, make the old one a verification key for a
 * while: clients get the public part of both, and still accept the tokens they already have.
 */
@Configuration
class SigningKeys {
  private static final Logger LOGGER = LoggerFactory.getLogger(SigningKeys.class);

  @ConfigurationProperties("application.oauth2")
  record Settings(@Nullable String signingKey, @Nullable List<String> verificationKeys) {}

  private final RSAKey signingKey;
  private final List<JWK> publicKeys = new ArrayList<>();

  SigningKeys(Settings settings, @Value("${application.production}") boolean production) {
    this.signingKey = signingKey(settings.signingKey(), production);
    this.publicKeys.add(this.signingKey.toPublicJWK());
    if (settings.verificationKeys() != null) addVerificationKeys(settings.verificationKeys());
  }

  private static RSAKey signingKey(@Nullable String configured, boolean production) {
    if (configured != null && !configured.isBlank()) {
      var key = new PemKey("OAUTH2_SIGNING_KEY", configured).asPrivate();
      LOGGER.info("Signing OAuth2 tokens with key {}", key.getKeyID());
      return key;
    }
    var key = PemKey.generate();
    LOGGER.warn(
        "No OAuth2 signing key is configured, so a temporary key {} is used. Tokens signed with"
            + " it stop working when Gamma restarts. Set OAUTH2_SIGNING_KEY to keep them.",
        key.getKeyID());
    if (production) {
      LOGGER.warn(
          "Running in production without OAUTH2_SIGNING_KEY is deprecated. Gamma v3 will refuse"
              + " to start without it.");
    }
    return key;
  }

  private void addVerificationKeys(List<String> configured) {
    var ids = new HashSet<>(List.of(this.signingKey.getKeyID()));
    for (String value : configured) {
      if (value.isBlank()) continue;
      var key = new PemKey("OAUTH2_VERIFICATION_KEYS", value).asPublic();
      if (!ids.add(key.getKeyID())) {
        throw new IllegalStateException(
            "The OAuth2 key " + key.getKeyID() + " is configured more than once");
      }
      LOGGER.info("Publishing OAuth2 verification key {}", key.getKeyID());
      this.publicKeys.add(key);
    }
  }

  /** What clients can read, to check tokens themselves. */
  @Bean
  JWKSource<SecurityContext> publishedKeys() {
    return new ImmutableJWKSet<>(new JWKSet(this.publicKeys));
  }

  @Bean
  JwtEncoder jwtEncoder() {
    return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(this.signingKey)));
  }

  /** For the access tokens that clients send back. */
  @Bean
  JwtDecoder jwtDecoder() {
    return NimbusJwtDecoder.withJwkSource(publishedKeys()).build();
  }
}
