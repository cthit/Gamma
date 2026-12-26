package it.chalmers.gamma.oauth;

import static it.chalmers.gamma.oauth.PemKeyTest.pair;
import static it.chalmers.gamma.oauth.PemKeyTest.privatePem;
import static it.chalmers.gamma.oauth.PemKeyTest.publicPem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import java.security.KeyPair;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;

/** An operator who replaces the key that tokens are signed with. */
class SigningKeysTest {

  private static final KeyPair OLD = pair("RSA", 2048);
  private static final KeyPair NEW = pair("RSA", 2048);

  @Test
  void tokensOfTheOldKeyAreAcceptedWhileItIsAVerificationKey() {
    String token = tokenOf(keys(privatePem(OLD)));

    var replaced = keys(privatePem(NEW), publicPem(OLD));

    assertThat(replaced.jwtDecoder().decode(token).getSubject()).isEqualTo("alice");
    assertThat(replaced.jwtDecoder().decode(tokenOf(replaced)).getHeaders())
        .containsEntry("kid", id(NEW));
    var withoutOld = keys(privatePem(NEW)).jwtDecoder();
    assertThatThrownBy(() -> withoutOld.decode(token)).isInstanceOf(JwtException.class);
  }

  @Test
  void clientsCanReadThePublicPartOfBothKeys() throws Exception {
    var published = published(keys(privatePem(NEW), privatePem(OLD)));

    assertThat(published).extracting(JWK::getKeyID).containsExactly(id(NEW), id(OLD));
    assertThat(published).noneMatch(JWK::isPrivate);
  }

  @Test
  void anEmptyVerificationKeyIsNone() throws Exception {
    assertThat(published(keys(privatePem(NEW), "", " ")))
        .extracting(JWK::getKeyID)
        .containsExactly(id(NEW));
  }

  @Test
  void theSameKeyTwiceIsRefused() {
    assertThatThrownBy(() -> keys(privatePem(NEW), publicPem(NEW)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("The OAuth2 key " + id(NEW) + " is configured more than once");
  }

  private static SigningKeys keys(String signing, String... verification) {
    return new SigningKeys(new SigningKeys.Settings(signing, List.of(verification)), true);
  }

  private static String tokenOf(SigningKeys keys) {
    var claims = JwtClaimsSet.builder().subject("alice").build();
    return keys.jwtEncoder().encode(JwtEncoderParameters.from(claims)).getTokenValue();
  }

  private static List<JWK> published(SigningKeys keys) throws Exception {
    return keys.publishedKeys().get(new JWKSelector(new JWKMatcher.Builder().build()), null);
  }

  private static String id(KeyPair pair) {
    return new PemKey("THE_SETTING", publicPem(pair)).asPublic().getKeyID();
  }
}
