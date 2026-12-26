package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Mail about accounts waits in the database, which must not tell anyone what it says. */
class QueuedMailTest extends GammaTest {

  private OwnAccount own;

  @BeforeEach
  void someoneAskedForAnotherEmail() {
    this.own = new OwnAccount(signIn(given.member("bobby")));
    own.changeEmail("new@example.org", Given.PASSWORD);
  }

  @Test
  void theAddressAndTheLinkCannotBeReadInTheDatabase() {
    var queued = Stored.everything(db).get("g_notification_outbox");

    assertThat(queued).contains("v1:").doesNotContain("example.org", "token", "Confirm");
  }

  @Test
  void aMailThatIsMovedToAnotherDeliveryIsNotSent() {
    db.update("UPDATE g_notification_outbox SET delivery_id=gen_random_uuid()");

    assertThat(mailTo("new@example.org")).isEmpty();
  }

  @Test
  void aMailIsSentOnceAndThenErased() {
    assertThat(mailTo("new@example.org")).hasSize(1);

    assertThat(db.queryForMap("SELECT payload,attempts FROM g_notification_outbox"))
        .containsEntry("payload", null);
    db.update("UPDATE g_notification_outbox SET retry_after=now()");
    assertThat(mailTo("new@example.org")).hasSize(1);
  }

  @Test
  void aMailThatTheServerDidNotTakeIsSentLaterAsTheSameDelivery() {
    mailServer.breakDown();
    jobs.deliverMail();
    mailServer.repair();
    jobs.deliverMail();
    assertThat(mailTo("new@example.org")).isEmpty();

    db.update("UPDATE g_notification_outbox SET retry_after=now()");

    var id = db.queryForObject("SELECT delivery_id::text FROM g_notification_outbox", String.class);
    assertThat(mailTo("new@example.org"))
        .singleElement()
        .satisfies(mail -> {
          assertThat(mail.deliveryId()).isEqualTo(id);
          assertThat(own.openEmailLink(mail.find("token=(\\S+)")).getValid()).isTrue();
        });
  }
}
