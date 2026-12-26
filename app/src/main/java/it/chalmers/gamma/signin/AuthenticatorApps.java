package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.EncryptedText;
import it.chalmers.gamma.platform.MasterSecret;
import it.chalmers.gamma.platform.db.Db;
import jakarta.annotation.PostConstruct;
import java.time.Instant;
import org.springframework.stereotype.Repository;

/**
 * The authenticator apps people have set up. Each account has at most one.
 *
 * <p>A code is right for some time, but only once: the time step of the last one is kept.
 */
@Repository
public class AuthenticatorApps {

  private final Db db;
  private final EncryptedText encryption;

  AuthenticatorApps(Db db, MasterSecret secret) {
    this.db = db;
    this.encryption = new EncryptedText(secret, "Gamma TOTP secret v1");
  }

  /** Gamma does not start with the wrong application secret, or everyone would be locked out. */
  @PostConstruct
  void checkThatAllCanBeRead() {
    record Stored(UserId user, String secret) {}
    var all =
        this.db.list(
            "SELECT user_id, secret FROM g_user_totp",
            row -> new Stored(new UserId(row.uuid("user_id")), row.text("secret")));
    for (var stored : all) {
      try {
        this.encryption.decrypt(stored.user().value(), stored.secret());
      } catch (IllegalStateException failure) {
        throw new IllegalStateException(
            "Can't decrypt the authenticator app secret of user "
                + stored.user().value()
                + ". Restore the application secret from a backup, or delete the rows in"
                + " g_user_totp that can't be decrypted.",
            failure);
      }
    }
  }

  /** The code that proved that the app works can't be used again to sign in. */
  public void save(UserId user, TotpSecret secret, long usedTimeStep) {
    this.db.update(
        """
        INSERT INTO g_user_totp (user_id, secret, last_used_time_step, created_at)
        VALUES (?, ?, ?, clock_timestamp())
        ON CONFLICT (user_id) DO UPDATE
          SET secret = excluded.secret, last_used_time_step = excluded.last_used_time_step,
              created_at = excluded.created_at
        """,
        user,
        this.encryption.encrypt(user.value(), secret.value()),
        usedTimeStep);
  }

  /** Whether this is the code the app shows now. If it is, it is used up. */
  boolean use(UserId user, String code) {
    var now = Instant.now();
    var stored =
        this.db.find(
            "SELECT secret FROM g_user_totp WHERE user_id = ?", row -> row.text("secret"), user);
    if (stored.isEmpty()) return false;
    var secret = new TotpSecret(this.encryption.decrypt(user.value(), stored.get()));
    var timeStep = TotpCodes.matchingTimeStep(secret, code, now);
    return timeStep.isPresent()
        && this.db.update(
                """
                UPDATE g_user_totp SET last_used_time_step = ?
                WHERE user_id = ? AND secret = ? AND last_used_time_step < ?
                """,
                timeStep.getAsLong(),
                user,
                stored.get(),
                timeStep.getAsLong())
            == 1;
  }

  public void remove(UserId user) {
    this.db.update("DELETE FROM g_user_totp WHERE user_id = ?", user);
  }
}
