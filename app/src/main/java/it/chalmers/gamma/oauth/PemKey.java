package it.chalmers.gamma.oauth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.ssl.pem.PemContent;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.util.ResourceUtils;

/**
 * An RSA key that an operator gave Gamma in PEM format: the text itself, or a path or URL to it.
 *
 * <p>If something is wrong with it, Gamma does not start, and the error names the setting.
 */
final class PemKey {

  private static final int MIN_BITS = 2048;

  private static final Pattern PUBLIC_KEY =
      Pattern.compile("-----BEGIN PUBLIC KEY-----([A-Za-z0-9+/=\\s]+)-----END PUBLIC KEY-----");

  private final String setting;
  private final String pem;

  /** {@code setting} is the name of the environment variable with this {@code value}. */
  PemKey(String setting, String value) {
    this.setting = setting;
    this.pem = pem(value);
  }

  private String pem(String value) {
    if (PemContent.isPresentInText(value)) return value;
    if (value.contains("-----") || value.contains("\n")) {
      throw new IllegalStateException(this.setting + " contains malformed PEM content");
    }
    String location = value.trim();
    var resource =
        ResourceUtils.isUrl(location)
            ? new DefaultResourceLoader().getResource(location)
            : new FileSystemResource(location);
    try {
      String content = resource.getContentAsString(StandardCharsets.UTF_8);
      if (PemContent.isPresentInText(content)) return content;
      throw new IllegalStateException(location + " in " + this.setting + " is not a PEM file");
    } catch (IOException e) {
      throw new IllegalStateException("Could not read " + location + " in " + this.setting, e);
    }
  }

  /** A key to sign with. */
  RSAKey asPrivate() {
    if (PUBLIC_KEY.matcher(this.pem).find()) {
      throw new IllegalStateException(this.setting + " must be a private key, not a public key");
    }
    var key = privateKey();
    return jwk(publicKeyOf(key), key);
  }

  /** A key to check signatures with. Of a private key only the public part is used. */
  RSAKey asPublic() {
    var found = PUBLIC_KEY.matcher(this.pem);
    return jwk(found.find() ? publicKey(found.group(1)) : publicKeyOf(privateKey()), null);
  }

  private RSAPublicKey publicKey(String base64) {
    try {
      byte[] encoded = Base64.getMimeDecoder().decode(base64.strip());
      return (RSAPublicKey)
          KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(encoded));
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      throw new IllegalStateException(this.setting + " contains an invalid RSA public key", e);
    }
  }

  private RSAPrivateCrtKey privateKey() {
    PrivateKey key;
    try {
      key = PemContent.of(this.pem).getPrivateKey();
    } catch (RuntimeException e) {
      throw new IllegalStateException(
          this.setting + " contains an invalid or password protected private key", e);
    }
    if (key == null) {
      throw new IllegalStateException(this.setting + " does not contain a private key");
    }
    if (key instanceof RSAPrivateCrtKey rsa) return rsa;
    throw new IllegalStateException(this.setting + " must contain an RSA key");
  }

  private RSAPublicKey publicKeyOf(RSAPrivateCrtKey key) {
    try {
      return (RSAPublicKey)
          KeyFactory.getInstance("RSA")
              .generatePublic(new RSAPublicKeySpec(key.getModulus(), key.getPublicExponent()));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(this.setting + " contains an invalid RSA private key", e);
    }
  }

  private RSAKey jwk(RSAPublicKey publicKey, @Nullable RSAPrivateCrtKey privateKey) {
    int bits = publicKey.getModulus().bitLength();
    if (bits < MIN_BITS) {
      throw new IllegalStateException(
          "%s contains a %d bit RSA key, but keys must be at least %d bits"
              .formatted(this.setting, bits, MIN_BITS));
    }
    return withId(publicKey, privateKey);
  }

  /** A new key, for a Gamma that was not given any. */
  static RSAKey generate() {
    try {
      var generator = KeyPairGenerator.getInstance("RSA");
      generator.initialize(MIN_BITS);
      var pair = generator.generateKeyPair();
      return withId((RSAPublicKey) pair.getPublic(), (RSAPrivateCrtKey) pair.getPrivate());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Could not generate a temporary OAuth2 signing key", e);
    }
  }

  /** The id is made from the key itself, so the same key has the same id after a restart. */
  private static RSAKey withId(RSAPublicKey publicKey, @Nullable RSAPrivateCrtKey privateKey) {
    try {
      return new RSAKey.Builder(publicKey)
          .privateKey(privateKey)
          .keyUse(KeyUse.SIGNATURE)
          .algorithm(JWSAlgorithm.RS256)
          .keyIDFromThumbprint()
          .build();
    } catch (JOSEException e) {
      throw new IllegalStateException("Could not make an id for an OAuth2 key", e);
    }
  }
}
