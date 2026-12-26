package it.chalmers.gamma.mail;

import it.chalmers.gamma.platform.EncryptedText;
import it.chalmers.gamma.platform.MasterSecret;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Row;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mail that waits to be delivered, encrypted.
 *
 * <p>What is delivered stays without its content until it expires, so that its id cannot be used
 * again.
 */
@Repository
class MailOutbox {

  private static final int LONGEST_WAIT_SECONDS = 900;

  private final Db db;
  private final EncryptedText cipher;

  MailOutbox(Db db, MasterSecret secret) {
    this.db = db;
    this.cipher = new EncryptedText(secret, "Gamma notification payload v1");
  }

  /** False if mail with this id was already added. */
  @Transactional
  public boolean add(UUID id, String content, Duration lifetime) {
    return this.db.update(
            """
            INSERT INTO g_notification_outbox (delivery_id, payload, expires_at)
            VALUES (?, ?, clock_timestamp() + ? * INTERVAL '1 second')
            ON CONFLICT DO NOTHING
            """,
            id,
            this.cipher.encrypt(id, content),
            seconds(lifetime))
        == 1;
  }

  /** Keeps what is there if it has the same id. */
  @Transactional
  public void replace(UUID challenge, UUID id, String content, Duration lifetime) {
    this.db.lock(Lock.MAIL, challenge.toString());
    // Not left to ON CONFLICT, which can miss a row that is being delivered and then fail.
    if (this.db.exists("SELECT 1 FROM g_notification_outbox WHERE delivery_id = ?", id)) return;
    this.db.update(
        """
        INSERT INTO g_notification_outbox (challenge_id, delivery_id, payload, expires_at)
        VALUES (?, ?, ?, clock_timestamp() + ? * INTERVAL '1 second')
        ON CONFLICT (challenge_id) DO UPDATE SET
          delivery_id = excluded.delivery_id, payload = excluded.payload,
          expires_at = excluded.expires_at, attempts = 0, retry_after = clock_timestamp()
        """,
        challenge,
        id,
        this.cipher.encrypt(id, content),
        seconds(lifetime));
  }

  @Transactional
  public void remove(UUID challenge) {
    this.db.update("DELETE FROM g_notification_outbox WHERE challenge_id = ?", challenge);
  }

  private static long seconds(Duration lifetime) {
    if (lifetime.toSeconds() <= 0)
      throw new IllegalArgumentException("Expected a positive lifetime");
    return lifetime.toSeconds();
  }

  /** Mail that is being delivered. Others can take it again after two minutes. */
  record Taken(UUID id, int attempt, String encrypted) {

    static Taken read(Row row) {
      return new Taken(row.uuid("delivery_id"), row.number("attempts"), row.text("payload"));
    }

    @Override
    public String toString() {
      return "Taken[" + this.id + ", attempt=" + this.attempt + "]";
    }
  }

  Optional<Taken> takeNext() {
    return take(null);
  }

  /** Empty if it is already delivered, or taken by another. */
  Optional<Taken> take(@Nullable UUID id) {
    return this.db.find(
        """
        WITH due AS (
          SELECT delivery_id FROM g_notification_outbox
          WHERE payload IS NOT NULL AND retry_after <= now() AND expires_at > now()
            AND (CAST(? AS uuid) IS NULL OR delivery_id = ?)
          ORDER BY retry_after, delivery_id LIMIT 1 FOR UPDATE SKIP LOCKED
        )
        UPDATE g_notification_outbox o
        SET attempts = attempts + 1, retry_after = now() + INTERVAL '2 minutes'
        FROM due WHERE o.delivery_id = due.delivery_id
        RETURNING o.delivery_id, o.attempts, o.payload
        """,
        Taken::read,
        id,
        id);
  }

  String content(Taken mail) {
    return this.cipher.decrypt(mail.id(), mail.encrypted());
  }

  /** False if it was withdrawn, replaced or taken again since. */
  boolean isStillWanted(Taken mail) {
    return this.db.exists(
        """
        SELECT 1 FROM g_notification_outbox
        WHERE delivery_id = ? AND attempts = ?
          AND payload IS NOT NULL AND expires_at > clock_timestamp()
        """,
        mail.id(),
        mail.attempt());
  }

  void delivered(Taken mail) {
    this.db.update(
        """
        UPDATE g_notification_outbox SET payload = NULL
        WHERE delivery_id = ? AND attempts = ? AND payload IS NOT NULL
        """,
        mail.id(),
        mail.attempt());
  }

  /** Waits twice as long after each attempt: 5 seconds, 10, 20 and so on. */
  void tryLater(Taken mail) {
    int wait = Math.min(LONGEST_WAIT_SECONDS, 5 << Math.min(8, mail.attempt() - 1));
    this.db.update(
        """
        UPDATE g_notification_outbox SET retry_after = now() + ? * INTERVAL '1 second'
        WHERE delivery_id = ? AND attempts = ? AND payload IS NOT NULL
        """,
        wait,
        mail.id(),
        mail.attempt());
  }

  void removeExpired() {
    this.db.update("DELETE FROM g_notification_outbox WHERE expires_at <= now()");
  }
}
