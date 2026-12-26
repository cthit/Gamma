package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The forms in which an operator can give Gamma a key, and what they read when it is wrong. */
class PemKeyTest {

  private static final KeyPair PAIR = pair("RSA", 2048);

  @Test
  void aPrivateKeySignsAndItsPublicPartHasTheSameId() {
    var signing = key(privatePem(PAIR)).asPrivate();

    assertThat(signing.isPrivate()).isTrue();
    assertThat(key(privatePem(PAIR)).asPublic().isPrivate()).isFalse();
    assertThat(key(privatePem(PAIR)).asPublic().getKeyID()).isEqualTo(signing.getKeyID());
    assertThat(key(publicPem(PAIR)).asPublic().getKeyID()).isEqualTo(signing.getKeyID());
    assertThat(PemKey.generate().getKeyID()).isNotEqualTo(signing.getKeyID());
  }

  @Test
  void theKeyCanBeInAFile(@TempDir Path directory) throws Exception {
    var file = Files.writeString(directory.resolve("key.pem"), privatePem(PAIR));
    String id = key(privatePem(PAIR)).asPrivate().getKeyID();

    assertThat(key(" " + file + " ").asPrivate().getKeyID()).isEqualTo(id);
    assertThat(key(file.toUri().toString()).asPrivate().getKeyID()).isEqualTo(id);
  }

  @Test
  void aFileWithoutAKeyIsNamed(@TempDir Path directory) throws Exception {
    var empty = Files.writeString(directory.resolve("empty.pem"), "nothing");
    var missing = directory.resolve("missing.pem");

    assertRefused(() -> key(empty.toString()), empty + " in THE_SETTING is not a PEM file");
    assertRefused(() -> key(missing.toString()), "Could not read " + missing + " in THE_SETTING");
  }

  @Test
  void aPublicKeyCannotSign() {
    assertRefused(
        () -> key(publicPem(PAIR)).asPrivate(),
        "THE_SETTING must be a private key, not a public key");
  }

  @Test
  void aShortKeyIsRefused() {
    var shortPair = pair("RSA", 1024);
    String problem = "THE_SETTING contains a 1024 bit RSA key, but keys must be at least 2048 bits";

    assertRefused(() -> key(privatePem(shortPair)).asPrivate(), problem);
    assertRefused(() -> key(publicPem(shortPair)).asPublic(), problem);
  }

  @Test
  void onlyRsaKeysAreAccepted() {
    var other = pair("EC", 256);

    assertRefused(() -> key(privatePem(other)).asPrivate(), "THE_SETTING must contain an RSA key");
    assertRefused(
        () -> key(publicPem(other)).asPublic(), "THE_SETTING contains an invalid RSA public key");
  }

  @Test
  void rubbishIsRefused() {
    assertRefused(
        () -> key("-----BEGIN PRIVATE KEY-----"), "THE_SETTING contains malformed PEM content");
    assertRefused(
        () -> key("-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----").asPrivate(),
        "THE_SETTING contains an invalid or password protected private key");
  }

  private static void assertRefused(ThrowingCallable use, String problem) {
    assertThatThrownBy(use).isInstanceOf(IllegalStateException.class).hasMessage(problem);
  }

  private static PemKey key(String value) {
    return new PemKey("THE_SETTING", value);
  }

  private static KeyPair pair(String algorithm, int size) {
    try {
      var generator = KeyPairGenerator.getInstance(algorithm);
      generator.initialize(size);
      return generator.generateKeyPair();
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  private static String privatePem(KeyPair pair) {
    return pem("PRIVATE KEY", pair.getPrivate());
  }

  private static String publicPem(KeyPair pair) {
    return pem("PUBLIC KEY", pair.getPublic());
  }

  private static String pem(String type, Key key) {
    return "-----BEGIN %s-----\n%s\n-----END %s-----"
        .formatted(type, Base64.getMimeEncoder().encodeToString(key.getEncoded()), type);
  }
}
