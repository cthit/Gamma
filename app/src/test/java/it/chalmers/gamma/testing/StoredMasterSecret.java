package it.chalmers.gamma.testing;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import javax.crypto.KDF;
import javax.crypto.SecretKey;
import javax.crypto.spec.HKDFParameterSpec;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Derives the keys with which Gamma encrypts and signs, without using Gamma for it. What is stored
 * must stay readable after an upgrade, so neither the purposes nor the formats may change.
 */
public record StoredMasterSecret(byte[] value) {

  public static StoredMasterSecret of(JdbcTemplate db) {
    return new StoredMasterSecret(
        db.queryForObject(
            "SELECT value FROM g_application_secret WHERE name='master'", byte[].class));
  }

  public SecretKey key(String purpose, String algorithm) {
    try {
      return KDF.getInstance("HKDF-SHA256")
          .deriveKey(
              algorithm,
              HKDFParameterSpec.ofExtract()
                  .addIKM(this.value)
                  .thenExpand(purpose.getBytes(StandardCharsets.UTF_8), 32));
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }
}
