package it.chalmers.gamma.testing;

import it.chalmers.gamma.mail.MailPurpose.Challenge;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.mail.NotificationOutbox;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;

public class QueuedMail implements MailService {
  private final NotificationOutbox outbox;
  public Consumer<Challenge> beforeCancel = challenge -> {};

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
