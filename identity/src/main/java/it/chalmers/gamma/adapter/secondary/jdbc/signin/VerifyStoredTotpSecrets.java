package it.chalmers.gamma.adapter.secondary.jdbc.signin;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Refuses to start if a stored authenticator app secret can't be decrypted, which happens when the
 * master secret in g_application_secret was lost or changed. Otherwise the affected users would
 * only find out when they fail to sign in.
 */
@Component
public class VerifyStoredTotpSecrets {

  private final JdbcTemplate db;
  private final TotpSecretCipher cipher;

  public VerifyStoredTotpSecrets(JdbcTemplate db, TotpSecretCipher cipher) {
    this.db = db;
    this.cipher = cipher;
  }

  @PostConstruct
  public void verifyStoredSecrets() {
    verify(
        this.db.query(
            "SELECT user_id,secret FROM g_user_totp",
            (r, n) -> new Stored(r.getObject(1, UUID.class), r.getString(2))),
        this.cipher);
  }

  record Stored(UUID userId, String secret) {}

  static void verify(List<Stored> stored, TotpSecretCipher cipher) {
    for (Stored entry : stored) {
      try {
        cipher.decrypt(entry.userId, entry.secret);
      } catch (IllegalStateException failure) {
        throw new IllegalStateException(
            "Can't decrypt the authenticator app secret of user "
                + entry.userId
                + ". Restore g_application_secret from a backup, or delete the rows in g_user_totp"
                + " that can't be decrypted.",
            failure);
      }
    }
  }
}
