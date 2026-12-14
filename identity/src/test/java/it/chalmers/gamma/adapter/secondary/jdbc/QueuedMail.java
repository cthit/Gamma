package it.chalmers.gamma.adapter.secondary.jdbc;

import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailService;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;

public class QueuedMail implements MailService {
  private final NotificationOutbox outbox;
  Consumer<Challenge> beforeCancel = challenge -> {};

  public QueuedMail(NotificationOutbox outbox) {
    this.outbox = outbox;
  }

  private UUID key(Challenge challenge) {
    return UUID.nameUUIDFromBytes(
        (challenge.flow() + "|" + challenge.scope()).getBytes(StandardCharsets.UTF_8));
  }

  public void sendChallenge(
      Challenge challenge, String email, String subject, String body, Duration usableFor) {
    outbox.replace(key(challenge), UUID.randomUUID(), body, usableFor);
  }

  public void cancelChallenge(Challenge challenge) {
    beforeCancel.accept(challenge);
    outbox.cancel(key(challenge));
  }

  public void sendSecurityNotification(String to, String subject, String body) {
    throw new AssertionError();
  }
}
