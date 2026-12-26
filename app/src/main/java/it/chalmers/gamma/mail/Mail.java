package it.chalmers.gamma.mail;

import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.MasterSecret;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends mail.
 *
 * <p>Mail is first put in the outbox in the database. Within a transaction it is sent if and only
 * if the transaction is saved, by {@link #deliverWaiting} moments later. Mail that cannot be
 * delivered is tried again until it is too old to be of use.
 */
@Component
public class Mail {

  private static final Logger LOGGER = LoggerFactory.getLogger(Mail.class);

  /**
   * A link or code that can't be delivered within this time is given up, also if it is valid for
   * longer. The person has asked for another by then.
   */
  private static final Duration LONGEST_CHALLENGE_DELIVERY = Duration.ofMinutes(10);

  private static final Duration LONGEST_DELIVERY = Duration.ofDays(1);
  private static final int BATCH = 20;

  private final MailOutbox outbox;
  private final GotifyMailClient server;
  private final JsonMapper json;
  private final SecretKey digestKey;
  private final SecretKey challengeKey;
  private final ZoneId digestZone;

  Mail(
      MailOutbox outbox,
      GotifyMailClient server,
      JsonMapper json,
      MasterSecret secret,
      @Value("${application.data-deletion.digest-zone}") String digestZone) {
    this.outbox = outbox;
    this.server = server;
    this.json = json;
    this.digestKey = secret.deriveHmacKey("Gamma daily digest id v1");
    this.challengeKey = secret.deriveHmacKey("Gamma mail challenge id v1");
    this.digestZone = ZoneId.of(digestZone);
  }

  /** Replaces an earlier link or code of the same flow and owner that is not delivered yet. */
  public void sendChallenge(
      Challenge challenge, Email to, String subject, String body, Duration usableFor) {
    var lifetime =
        usableFor.compareTo(LONGEST_CHALLENGE_DELIVERY) < 0
            ? usableFor
            : LONGEST_CHALLENGE_DELIVERY;
    if (lifetime.toSeconds() <= 0) {
      withdraw(challenge);
      return;
    }
    var slot = challengeSlot(challenge);
    var id =
        challenge.attempt() == null
            ? UUID.randomUUID()
            : stableId(this.challengeKey, slot + "|" + challenge.attempt());
    this.outbox.replacePendingChallenge(
        stableId(this.challengeKey, slot), id, content(to, subject, body), lifetime);
    deliverIfOutsideTransaction(id);
  }

  /** Does not send a link or code that is no longer valid, if it is still waiting. */
  public void withdraw(Challenge challenge) {
    this.outbox.withdrawChallenge(stableId(this.challengeKey, challengeSlot(challenge)));
  }

  /** Tells people about something that happened to their account. */
  public void sendNotice(Email to, String subject, String body) {
    var id = UUID.randomUUID();
    this.outbox.enqueueOnce(id, content(to, subject, body), LONGEST_DELIVERY);
    deliverIfOutsideTransaction(id);
  }

  /** At most one a day to each address. False if today's is already sent. */
  public boolean sendDigest(Email to, String subject, String body) {
    var id = stableId(this.digestKey, LocalDate.now(this.digestZone) + "|" + to.value());
    if (!this.outbox.enqueueOnce(id, content(to, subject, body), LONGEST_DELIVERY)) return false;
    deliverIfOutsideTransaction(id);
    return true;
  }

  private static String challengeSlot(Challenge challenge) {
    return challenge.flow().name() + "|" + challenge.owner();
  }

  /** The same mail always gets the same id, which does not tell who it is to. */
  private static UUID stableId(SecretKey key, String identity) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      var bytes = ByteBuffer.wrap(mac.doFinal(identity.getBytes(StandardCharsets.UTF_8)));
      return new UUID(bytes.getLong(), bytes.getLong());
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  /** The names of the fields are stored in the outbox. */
  private record Content(String email, String subject, String body) {
    @Override
    public String toString() {
      return "Content[redacted]";
    }
  }

  private String content(Email to, String subject, String body) {
    return this.json.writeValueAsString(new Content(to.value(), subject, body));
  }

  private void deliverIfOutsideTransaction(UUID id) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) return;
    this.outbox.claim(id).ifPresent(this::deliver);
  }

  @Scheduled(fixedDelay = 500, scheduler = "notificationScheduler")
  public void deliverWaiting() {
    for (int i = 0; i < BATCH; i++) {
      var next = this.outbox.claimNext();
      if (next.isEmpty()) return;
      deliver(next.get());
    }
  }

  @Scheduled(fixedDelay = 60000)
  public void removeExpired() {
    this.outbox.removeExpired();
  }

  private void deliver(MailOutbox.DeliveryAttempt mail) {
    try {
      var content = this.json.readValue(this.outbox.content(mail), Content.class);
      if (!this.outbox.isCurrentAttempt(mail)) return;
      if (this.server.send(mail.id(), content.email(), content.subject(), content.body())) {
        this.outbox.markDelivered(mail);
        return;
      }
    } catch (RuntimeException failure) {
      LOGGER.warn("Could not deliver notification {} on attempt {}", mail.id(), mail.attempt());
    }
    this.outbox.scheduleRetry(mail);
  }
}
