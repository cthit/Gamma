package it.chalmers.gamma.mail;

import it.chalmers.gamma.platform.EncryptedText;
import it.chalmers.gamma.platform.MasterSecret;
import it.chalmers.gamma.platform.RetryBackoff;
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

  private final Db db;
  private final EncryptedText cipher;

  MailOutbox(Db db, MasterSecret secret) {
    this.db = db;
    this.cipher = new EncryptedText(secret, "Gamma notification payload v1");
  }

  /** False if mail with this id was already added. */
  @Transactional
  public boolean enqueueOnce(UUID id, String content, Duration lifetime) {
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
  public void replacePendingChallenge(
      UUID challenge, UUID deliveryId, String content, Duration lifetime) {
    this.db.lock(Lock.MAIL, challenge.toString());
    if (alreadyQueuedOrDelivered(deliveryId)) return;
    this.db.update(
        """
        INSERT INTO g_notification_outbox (challenge_id, delivery_id, payload, expires_at)
        VALUES (?, ?, ?, clock_timestamp() + ? * INTERVAL '1 second')
        ON CONFLICT (challenge_id) DO UPDATE SET
          delivery_id = excluded.delivery_id, payload = excluded.payload,
          expires_at = excluded.expires_at, attempts = 0, retry_after = clock_timestamp()
        """,
        challenge,
        deliveryId,
        this.cipher.encrypt(deliveryId, content),
        seconds(lifetime));
  }

  private boolean alreadyQueuedOrDelivered(UUID deliveryId) {
    return this.db.exists("SELECT 1 FROM g_notification_outbox WHERE delivery_id = ?", deliveryId);
  }

  @Transactional
  public void withdrawChallenge(UUID challenge) {
    this.db.update("DELETE FROM g_notification_outbox WHERE challenge_id = ?", challenge);
  }

  private static long seconds(Duration lifetime) {
    if (lifetime.toSeconds() <= 0)
      throw new IllegalArgumentException("Expected a positive lifetime");
    return lifetime.toSeconds();
  }

  /** Mail that is being delivered. Others can take it again after two minutes. */
  record DeliveryAttempt(UUID id, int attempt, String encrypted) {

    static DeliveryAttempt read(Row row) {
      return new DeliveryAttempt(
          row.uuid("delivery_id"), row.number("attempts"), row.text("payload"));
    }

    @Override
    public String toString() {
      return "DeliveryAttempt[" + this.id + ", attempt=" + this.attempt + "]";
    }
  }

  Optional<DeliveryAttempt> claimNext() {
    return claim(null);
  }

  /** Empty if it is already delivered, or taken by another. */
  Optional<DeliveryAttempt> claim(@Nullable UUID id) {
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
        DeliveryAttempt::read,
        id,
        id);
  }

  String content(DeliveryAttempt mail) {
    return this.cipher.decrypt(mail.id(), mail.encrypted());
  }

  /** False if it was withdrawn, replaced or taken again since. */
  boolean isCurrentAttempt(DeliveryAttempt mail) {
    return this.db.exists(
        """
        SELECT 1 FROM g_notification_outbox
        WHERE delivery_id = ? AND attempts = ?
          AND payload IS NOT NULL AND expires_at > clock_timestamp()
        """,
        mail.id(),
        mail.attempt());
  }

  void markDelivered(DeliveryAttempt mail) {
    this.db.update(
        """
        UPDATE g_notification_outbox SET payload = NULL
        WHERE delivery_id = ? AND attempts = ? AND payload IS NOT NULL
        """,
        mail.id(),
        mail.attempt());
  }

  /** Waits twice as long after each attempt: 5 seconds, 10, 20 and so on. */
  void scheduleRetry(DeliveryAttempt mail) {
    this.db.update(
        """
        UPDATE g_notification_outbox SET retry_after = now() + ? * INTERVAL '1 second'
        WHERE delivery_id = ? AND attempts = ? AND payload IS NOT NULL
        """,
        RetryBackoff.secondsAfterFailure(mail.attempt()),
        mail.id(),
        mail.attempt());
  }

  void removeExpired() {
    this.db.update("DELETE FROM g_notification_outbox WHERE expires_at <= now()");
  }
}
