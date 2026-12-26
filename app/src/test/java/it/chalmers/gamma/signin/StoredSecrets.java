package it.chalmers.gamma.signin;

import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.StoredMasterSecret;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;

/** Signs like Gamma, whose cookies in the browsers must stay good after an upgrade. */
record StoredSecrets(StoredMasterSecret master) {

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
      mac.init(this.master.key("Gamma trusted browser v1", "HmacSHA256"));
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
}
