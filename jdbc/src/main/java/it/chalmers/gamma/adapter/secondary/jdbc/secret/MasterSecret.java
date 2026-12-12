package it.chalmers.gamma.adapter.secondary.jdbc.secret;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import javax.crypto.KDF;
import javax.crypto.SecretKey;
import javax.crypto.spec.HKDFParameterSpec;

public final class MasterSecret {

  public static final int BYTES = 32;

  private final byte[] value;

  public MasterSecret(byte[] value) {
    if (value == null || value.length != BYTES) {
      throw new IllegalArgumentException("The master secret must be " + BYTES + " bytes");
    }
    this.value = value.clone();
  }

  public SecretKey deriveAesKey(String purpose) {
    try {
      return KDF.getInstance("HKDF-SHA256")
          .deriveKey("AES", spec(this.value, purpose.getBytes(StandardCharsets.UTF_8), BYTES));
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("Could not derive the key for " + purpose, failure);
    }
  }

  public SecretKey deriveHmacKey(String purpose) {
    try {
      return KDF.getInstance("HKDF-SHA256")
          .deriveKey(
              "HmacSHA256", spec(this.value, purpose.getBytes(StandardCharsets.UTF_8), BYTES));
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("Could not derive the key for " + purpose, failure);
    }
  }

  static byte[] hkdf(byte[] ikm, byte[] info, int length) throws GeneralSecurityException {
    return KDF.getInstance("HKDF-SHA256").deriveData(spec(ikm, info, length));
  }

  private static HKDFParameterSpec spec(byte[] ikm, byte[] info, int length) {
    return HKDFParameterSpec.ofExtract().addIKM(ikm).thenExpand(info, length);
  }

  @Override
  public String toString() {
    return "MasterSecret[redacted]";
  }
}
