package it.chalmers.gamma.mail;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Someone who reads the database, or a copy of it, does not see codes, links or addresses. */
class QueueSecrecyTest extends GammaTest {

  private Queue queue;

  @BeforeEach
  void queue() {
    queue = new Queue(db, jobs);
  }

  @Test
  void nothingOfAMailCanBeReadInTheDatabase() {
    var alice = given.member("alice");
    mailServer.breakDown();
    signIn(alice, Duration.ZERO, Factor.PASSWORD).get("/login/email");

    String stored = queue.rows().toString();

    String payload = db.queryForObject("SELECT payload FROM g_notification_outbox", String.class);
    assertThat(payload).isNotBlank();
    mailServer.repair();
    queue.waitForNextAttempt();
    var mail = lastMailTo(alice.email());
    assertThat(stored).doesNotContain(mail.code(), mail.subject(), alice.email(), alice.id());
    byte[] bytes = Base64.getMimeDecoder().decode(payload.substring(payload.lastIndexOf(':') + 1));
    assertThat(new String(bytes, StandardCharsets.ISO_8859_1))
        .doesNotContain(mail.code(), alice.email());
  }

  @Test
  void theSameMailLooksDifferentEveryTimeItIsQueued() {
    queue.add("alice@example.org");
    var first = queue.rows().getFirst();
    db.update("DELETE FROM g_notification_outbox");

    jobs.sendDataDeletionDigest();

    var second = queue.rows().getFirst();
    assertThat(second.get("delivery_id")).isEqualTo(first.get("delivery_id"));
    assertThat(second.get("payload")).isNotEqualTo(first.get("payload"));
  }

  @Test
  void aMailMovedToAnotherPlaceInTheQueueIsNotSent() {
    queue.add("alice@example.org", "bruno@example.org");
    db.update(
        """
        UPDATE g_notification_outbox o SET payload=other.payload
        FROM g_notification_outbox other WHERE other.delivery_id<>o.delivery_id
        """);

    assertThat(mailTo("alice@example.org")).isEmpty();
    assertThat(mailTo("bruno@example.org")).isEmpty();
    assertThat(queue.waiting()).isEqualTo(2);
  }

  @Test
  void aMailThatCannotBeReadWaitsLikeOneThatCouldNotBeSentAndDoesNotStopTheRest() {
    queue.add("alice@example.org");
    db.update(
        "UPDATE g_notification_outbox SET payload='broken',retry_after=now()-INTERVAL '1 hour'");
    queue.add("bruno@example.org");

    assertThat(mailTo("bruno@example.org")).hasSize(1);
    assertThat(mailTo("alice@example.org")).isEmpty();
    assertThat(queue.waiting()).isOne();
    assertThat(queue.attempts("broken")).isOne();
  }
}
