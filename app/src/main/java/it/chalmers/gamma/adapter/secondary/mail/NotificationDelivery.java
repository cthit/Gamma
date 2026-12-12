package it.chalmers.gamma.adapter.secondary.mail;

import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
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
class NotificationDelivery implements MailQueue {
  private static final Logger LOGGER = LoggerFactory.getLogger(NotificationDelivery.class);
  private final NotificationOutbox outbox;
  private final GotifyMailClient client;
  private final JsonMapper json;
  private final SecretKey digestKey;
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
    this.zone = ZoneId.of(zone);
  }

  private record Message(String email, String subject, String body) {
    @Override
    public String toString() {
      return "Message[redacted]";
    }
  }

  @Override
  public boolean submit(Kind kind, String email, String subject, String body) {
    var id = kind == Kind.DIGEST ? digestId(email) : UUID.randomUUID();
    var payload = json.writeValueAsString(new Message(email, subject, body));
    boolean inserted = outbox.enqueue(id, payload, kind.lifetime);
    if (inserted && !TransactionSynchronizationManager.isActualTransactionActive()) {
      outbox.claim(id).ifPresent(this::deliver);
    }
    return inserted;
  }

  private UUID digestId(String email) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(digestKey);
      var identity = LocalDate.now(zone) + "|" + email;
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
