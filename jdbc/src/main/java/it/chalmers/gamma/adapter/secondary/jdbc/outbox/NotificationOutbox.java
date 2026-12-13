package it.chalmers.gamma.adapter.secondary.jdbc.outbox;

import it.chalmers.gamma.adapter.secondary.jdbc.secret.EncryptedText;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class NotificationOutbox {
  private final JdbcTemplate db;
  private final EncryptedText cipher;

  public NotificationOutbox(JdbcTemplate db, MasterSecret secret) {
    this.db = db;
    this.cipher = new EncryptedText(secret, "Gamma notification payload v1");
  }

  @Transactional
  public boolean enqueue(UUID id, String payload, Duration lifetime) {
    return db.update(
            """
            INSERT INTO g_notification_outbox(delivery_id,payload,expires_at)
            VALUES (?,?,clock_timestamp()+? * INTERVAL '1 second')
            ON CONFLICT DO NOTHING
            """,
            id,
            cipher.encrypt(id, payload),
            seconds(lifetime))
        == 1;
  }

  @Transactional
  public void replace(UUID challengeId, UUID id, String payload, Duration lifetime) {
    db.query(
        "SELECT pg_advisory_xact_lock(7102467, hashtext(?))",
        (row, n) -> null,
        challengeId.toString());
    db.update(
        """
        INSERT INTO g_notification_outbox(challenge_id,delivery_id,payload,expires_at)
        VALUES (?,?,?,clock_timestamp()+? * INTERVAL '1 second')
        ON CONFLICT(challenge_id) DO UPDATE SET
          delivery_id=excluded.delivery_id, payload=excluded.payload, expires_at=excluded.expires_at,
          attempts=0, retry_after=clock_timestamp()
        WHERE g_notification_outbox.delivery_id<>excluded.delivery_id
        """,
        challengeId,
        id,
        cipher.encrypt(id, payload),
        seconds(lifetime));
  }

  @Transactional
  public void cancel(UUID challengeId) {
    db.update("DELETE FROM g_notification_outbox WHERE challenge_id=?", challengeId);
  }

  private static long seconds(Duration lifetime) {
    if (lifetime.toSeconds() <= 0)
      throw new IllegalArgumentException("Expected a positive lifetime");
    return lifetime.toSeconds();
  }

  public record Claim(UUID id, int attempt, String ciphertext) {
    @Override
    public String toString() {
      return "Claim[" + id + ", attempt=" + attempt + "]";
    }
  }

  public Optional<Claim> next() {
    return claim(null);
  }

  public Optional<Claim> claim(UUID id) {
    return db
        .query(
            """
            WITH due AS (
              SELECT delivery_id FROM g_notification_outbox
              WHERE payload IS NOT NULL AND retry_after<=now() AND expires_at>now()
                AND (CAST(? AS uuid) IS NULL OR delivery_id=?)
              ORDER BY retry_after,delivery_id LIMIT 1 FOR UPDATE SKIP LOCKED
            )
            UPDATE g_notification_outbox o SET attempts=attempts+1,retry_after=now()+INTERVAL '2 minutes'
            FROM due WHERE o.delivery_id=due.delivery_id
            RETURNING o.delivery_id,o.attempts,o.payload
            """,
            (r, n) -> new Claim(r.getObject(1, UUID.class), r.getInt(2), r.getString(3)),
            id,
            id)
        .stream()
        .findFirst();
  }

  public String payload(Claim claim) {
    return cipher.decrypt(claim.id(), claim.ciphertext());
  }

  public boolean isCurrent(Claim claim) {
    return Boolean.TRUE.equals(
        db.queryForObject(
            """
            SELECT EXISTS (SELECT 1 FROM g_notification_outbox WHERE delivery_id=? AND attempts=?
              AND payload IS NOT NULL AND expires_at>clock_timestamp())
            """,
            Boolean.class,
            claim.id(),
            claim.attempt()));
  }

  public void acknowledge(Claim claim) {
    db.update(
        "UPDATE g_notification_outbox SET payload=NULL WHERE delivery_id=? AND attempts=? AND payload IS NOT NULL",
        claim.id(),
        claim.attempt());
  }

  public void retry(Claim claim) {
    int delay = Math.min(900, 5 << Math.min(8, claim.attempt() - 1));
    db.update(
        """
        UPDATE g_notification_outbox SET retry_after=now()+? * INTERVAL '1 second'
        WHERE delivery_id=? AND attempts=? AND payload IS NOT NULL
        """,
        delay,
        claim.id(),
        claim.attempt());
  }

  public int expire() {
    return db.update("DELETE FROM g_notification_outbox WHERE expires_at<=now()");
  }
}
