package it.chalmers.gamma.oauth;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Reads and writes grants the way Gamma stores them, without using Gamma for it. Grants outlive an
 * upgrade of Gamma, so this is a format that must not change.
 */
final class GrantPayload {

  private static final byte[] PURPOSE =
      "Gamma OAuth authorization v1".getBytes(StandardCharsets.UTF_8);
  private static final int NONCE = 12;

  private final SecretKey key;

  GrantPayload(JdbcTemplate db) {
    byte[] secret =
        db.queryForObject(
            "SELECT value FROM g_application_secret WHERE name='master'", byte[].class);
    try {
      this.key =
          KDF.getInstance("HKDF-SHA256")
              .deriveKey(
                  "AES", HKDFParameterSpec.ofExtract().addIKM(secret).thenExpand(PURPOSE, 32));
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  byte[] encrypt(UUID revision, byte[] content) throws GeneralSecurityException {
    byte[] nonce = Arrays.copyOf(PURPOSE, NONCE);
    byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce, revision).doFinal(content);
    byte[] stored = Arrays.copyOf(nonce, NONCE + encrypted.length);
    System.arraycopy(encrypted, 0, stored, NONCE, encrypted.length);
    return stored;
  }

  byte[] decrypt(UUID revision, byte[] stored) throws GeneralSecurityException {
    return cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(stored, NONCE), revision)
        .doFinal(stored, NONCE, stored.length - NONCE);
  }

  private Cipher cipher(int mode, byte[] nonce, UUID revision) throws GeneralSecurityException {
    var cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, this.key, new GCMParameterSpec(128, nonce));
    cipher.updateAAD(PURPOSE);
    cipher.updateAAD(revision.toString().getBytes(StandardCharsets.US_ASCII));
    return cipher;
  }

  static byte[] serialize(Object value) throws IOException {
    var bytes = new ByteArrayOutputStream();
    try (var objects = new ObjectOutputStream(bytes)) {
      objects.writeObject(value);
    }
    return bytes.toByteArray();
  }

  static Object deserialize(byte[] bytes) throws IOException, ClassNotFoundException {
    try (var objects = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
      return objects.readObject();
    }
  }

  /** What a code or token is found by, such as {@code hash("access_token", token)}. */
  static String hash(String kind, String token) throws GeneralSecurityException {
    return HexFormat.of()
        .formatHex(
            MessageDigest.getInstance("SHA-256")
                .digest((kind + ":" + token).getBytes(StandardCharsets.UTF_8)));
  }
}
