package it.chalmers.gamma.adapter.secondary.mail;

import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.datadeletion.DataDeletionDigestService;
import it.chalmers.gamma.app.mail.domain.MailPurpose;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Notice;
import it.chalmers.gamma.app.mail.domain.MailService;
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

@Component
class NotificationDelivery implements MailService, DataDeletionDigestService.Delivery {
  private static final Logger LOGGER = LoggerFactory.getLogger(NotificationDelivery.class);
  private static final Duration LONGEST_CHALLENGE_DELIVERY = Duration.ofMinutes(10);
  private final NotificationOutbox outbox;
  private final GotifyMailClient client;
  private final JsonMapper json;
  private final SecretKey digestKey;
  private final SecretKey challengeKey;
  private final ZoneId zone;

  NotificationDelivery(
      NotificationOutbox outbox,
      GotifyMailClient client,
      JsonMapper json,
      MasterSecret master,
      @Value("${application.data-deletion.digest-zone}") String zone) {
    this.outbox = outbox;
    this.client = client;
    this.json = json;
    this.digestKey = master.deriveHmacKey("Gamma daily digest id v1");
    this.challengeKey = master.deriveHmacKey("Gamma mail challenge id v1");
    this.zone = ZoneId.of(zone);
  }

  private record Message(String email, String subject, String body) {
    @Override
    public String toString() {
      return "Message[redacted]";
    }
  }

  @Override
  public void sendChallenge(
      Challenge challenge, String email, String subject, String body, Duration usableFor) {
    var lifetime =
        usableFor.compareTo(LONGEST_CHALLENGE_DELIVERY) < 0
            ? usableFor
            : LONGEST_CHALLENGE_DELIVERY;
    if (lifetime.toSeconds() <= 0) {
      outbox.cancel(key(challenge));
      return;
    }
    submit(challenge, email, subject, body, lifetime);
  }

  @Override
  public boolean enqueueDigest(Email recipient, String subject, String body) {
    return submit(Notice.DAILY_DIGEST, recipient.value(), subject, body, Duration.ofDays(1));
  }

  @Override
  public void sendSecurityNotification(String email, String subject, String body) {
    submit(Notice.SECURITY, email, subject, body, Duration.ofDays(1));
  }

  private boolean submit(
      MailPurpose purpose, String email, String subject, String body, Duration lifetime) {
    var id =
        switch (purpose) {
          case Notice.DAILY_DIGEST -> identifier(digestKey, LocalDate.now(zone) + "|" + email);
          case Challenge challenge when challenge.attempt() != null ->
              identifier(challengeKey, slot(challenge) + "|" + challenge.attempt());
          default -> UUID.randomUUID();
        };
    var payload = json.writeValueAsString(new Message(email, subject, body));
    if (purpose instanceof Challenge challenge) {
      outbox.replace(key(challenge), id, payload, lifetime);
    } else if (!outbox.enqueue(id, payload, lifetime)) {
      return false;
    }
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      outbox.claim(id).ifPresent(this::deliver);
    }
    return true;
  }

  @Override
  public void cancelChallenge(Challenge challenge) {
    outbox.cancel(key(challenge));
  }

  private UUID key(Challenge challenge) {
    return identifier(challengeKey, slot(challenge));
  }

  private static String slot(Challenge challenge) {
    return challenge.flow().name() + "|" + challenge.scope();
  }

  private static UUID identifier(SecretKey key, String identity) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      var bytes = ByteBuffer.wrap(mac.doFinal(identity.getBytes(StandardCharsets.UTF_8)));
      return new UUID(bytes.getLong(), bytes.getLong());
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  @Scheduled(fixedDelay = 500, scheduler = "notificationScheduler")
  public void drain() {
    for (int i = 0; i < 20; i++) {
      var claim = outbox.next();
      if (claim.isEmpty()) return;
      deliver(claim.get());
    }
  }

  @Scheduled(fixedDelay = 60000)
  public void expire() {
    outbox.expire();
  }

  private void deliver(NotificationOutbox.Claim claim) {
    try {
      var message = json.readValue(outbox.payload(claim), Message.class);
      if (!outbox.isCurrent(claim)) return;
      if (client.send(claim.id(), message.email(), message.subject(), message.body())) {
        outbox.acknowledge(claim);
        return;
      }
    } catch (RuntimeException failure) {
      LOGGER.warn("Could not deliver notification {} on attempt {}", claim.id(), claim.attempt());
    }
    outbox.retry(claim);
  }
}
