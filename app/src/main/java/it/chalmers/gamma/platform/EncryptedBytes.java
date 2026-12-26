package it.chalmers.gamma.platform;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypts values that are stored. A value is bound to the id it is stored under, so that it can't
 * be moved to another row.
 */
public final class EncryptedBytes {
  private static final int NONCE_BYTES = 12;

  private final byte[] purpose;
  private final SecretKey key;
  private final SecureRandom random = new SecureRandom();

  public EncryptedBytes(MasterSecret masterSecret, String keyPurpose) {
    this.purpose = keyPurpose.getBytes(StandardCharsets.UTF_8);
    this.key = masterSecret.deriveAesKey(keyPurpose);
  }

  public byte[] encrypt(UUID id, byte[] secret) {
    byte[] nonce = new byte[NONCE_BYTES];
    this.random.nextBytes(nonce);
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, this.key, new GCMParameterSpec(128, nonce));
      cipher.updateAAD(purpose);
      cipher.updateAAD(id.toString().getBytes(StandardCharsets.US_ASCII));
      byte[] ciphertext = cipher.doFinal(secret);
      byte[] stored = Arrays.copyOf(nonce, nonce.length + ciphertext.length);
      System.arraycopy(ciphertext, 0, stored, nonce.length, ciphertext.length);
      return stored;
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("Could not encrypt the protected value");
    }
  }

  public byte[] decrypt(UUID id, byte[] bytes) {
    try {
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
      return cipher.doFinal(bytes, NONCE_BYTES, bytes.length - NONCE_BYTES);
    } catch (GeneralSecurityException | IllegalArgumentException failure) {
      throw new IllegalStateException("Could not decrypt the protected value", failure);
    }
  }
}
