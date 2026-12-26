package it.chalmers.gamma.signin;

import it.chalmers.gamma.testing.Person;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;

/** Encrypts and signs like Gamma, whose stored secrets and cookies must stay readable. */
record StoredSecrets(byte[] value) {

  private static final String TOTP = "Gamma TOTP secret v1";

  /** One account in the cookie {@code gamma-trusted-browser}. */
  String trustedBrowser(Person person, Instant confirmedAt, long generation) {
    return trustedBrowser(person, confirmedAt, "." + generation, "|" + generation);
  }

  /** The cookie from before sessions had generations. */
  String oldTrustedBrowser(Person person, Instant confirmedAt) {
    return trustedBrowser(person, confirmedAt, "", "");
  }

  private String trustedBrowser(Person person, Instant at, String generation, String signed) {
    long millis = at.toEpochMilli();
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(key("Gamma trusted browser v1", "HmacSHA256"));
      byte[] signature =
          mac.doFinal((person.id() + "|" + millis + signed).getBytes(StandardCharsets.US_ASCII));
      return millis
          + generation
          + "."
          + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  String encryptedTotp(Person person, String secret) {
    byte[] nonce = new byte[12];
    try {
      var cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key(TOTP, "AES"), new GCMParameterSpec(128, nonce));
      cipher.updateAAD((TOTP + person.id()).getBytes(StandardCharsets.UTF_8));
      byte[] encrypted = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
      return "v1:"
          + Base64.getEncoder()
              .encodeToString(
                  ByteBuffer.allocate(12 + encrypted.length).put(nonce).put(encrypted).array());
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  private SecretKey key(String purpose, String algorithm) throws GeneralSecurityException {
    return KDF.getInstance("HKDF-SHA256")
        .deriveKey(
            algorithm,
            HKDFParameterSpec.ofExtract()
                .addIKM(this.value)
                .thenExpand(purpose.getBytes(StandardCharsets.UTF_8), 32));
  }
}
