package it.chalmers.gamma.adapter.secondary.jdbc.secret;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class EncryptedText {
  private static final String PREFIX = "v1:";
  private static final int NONCE_BYTES = 12;

  private final byte[] purpose;
  private final SecretKey key;
  private final SecureRandom random = new SecureRandom();

  public EncryptedText(MasterSecret masterSecret, String keyPurpose) {
    this.purpose = keyPurpose.getBytes(StandardCharsets.UTF_8);
    this.key = masterSecret.deriveAesKey(keyPurpose);
  }

  public String encrypt(UUID id, String secret) {
    byte[] nonce = new byte[NONCE_BYTES];
    this.random.nextBytes(nonce);
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, this.key, new GCMParameterSpec(128, nonce));
      cipher.updateAAD(purpose);
      cipher.updateAAD(id.toString().getBytes(StandardCharsets.US_ASCII));
      byte[] ciphertext = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
      byte[] stored = Arrays.copyOf(nonce, nonce.length + ciphertext.length);
      System.arraycopy(ciphertext, 0, stored, nonce.length, ciphertext.length);
      return PREFIX + Base64.getEncoder().encodeToString(stored);
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("Could not encrypt the protected value");
    }
  }

  public String decrypt(UUID id, String stored) {
    if (stored == null || !stored.startsWith(PREFIX)) {
      throw new IllegalStateException("The protected value is not encrypted");
    }
    try {
      byte[] bytes = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
      if (bytes.length < NONCE_BYTES + 16) {
        throw new IllegalArgumentException();
      }
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.DECRYPT_MODE,
          this.key,
          new GCMParameterSpec(128, Arrays.copyOf(bytes, NONCE_BYTES)));
      cipher.updateAAD(purpose);
      cipher.updateAAD(id.toString().getBytes(StandardCharsets.US_ASCII));
      return new String(
          cipher.doFinal(bytes, NONCE_BYTES, bytes.length - NONCE_BYTES), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException | IllegalArgumentException failure) {
      throw new IllegalStateException("Could not decrypt the protected value", failure);
    }
  }
}
