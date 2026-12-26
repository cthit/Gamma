package it.chalmers.gamma.platform;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

/** {@link EncryptedBytes} for text, in a column of text. */
public final class EncryptedText {
  private static final String PREFIX = "v1:";
  private final EncryptedBytes cipher;

  public EncryptedText(MasterSecret masterSecret, String keyPurpose) {
    cipher = new EncryptedBytes(masterSecret, keyPurpose);
  }

  public String encrypt(UUID id, String secret) {
    var ciphertext = cipher.encrypt(id, secret.getBytes(StandardCharsets.UTF_8));
    return PREFIX + Base64.getEncoder().encodeToString(ciphertext);
  }

  public String decrypt(UUID id, String stored) {
    if (stored == null || !stored.startsWith(PREFIX)) {
      throw new IllegalStateException("The protected value is not encrypted");
    }
    try {
      var ciphertext = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
      return new String(cipher.decrypt(id, ciphertext), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException failure) {
      throw new IllegalStateException("Could not decrypt the protected value", failure);
    }
  }
}
