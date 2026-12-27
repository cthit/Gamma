package it.chalmers.gamma.mail;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.EncryptedText;
import it.chalmers.gamma.platform.MasterSecret;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.testing.GammaTest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.json.JsonMapper;

class QueuedMailCompatibilityTest extends GammaTest {
  private static final MasterSecret TEST_KEY = new MasterSecret(new byte[32]);
  private static final Email ALICE = new Email("alice@example.org");
  private static final String SIGN_IN_PAYLOAD =
      "v1:lv+2SgMMooCZeWbgDpTjccOdleYS5ccs5iTddNhH+9/P7HYvpMoCpXS+7wzn76sVqtxjEXFgOsInzxCQ51oqtB4eLWtTMV2n+AM1nDKdhteFkCKRSdGZFBZ05secvvCwnrJe16f+fJzqrIPYayLRuyuU";

  @Autowired private JsonMapper json;
  @Autowired private TransactionOperations transactions;
  private Mail mail;

  @BeforeEach
  void useTheKeyOfTheRecordedQueue(@Autowired GotifyMailClient server) {
    var outbox = new MailOutbox(new Db(db), TEST_KEY);
    this.mail = new Mail(outbox, server, this.json, TEST_KEY, "UTC");
  }

  @Test
  void aChallengeQueuedBeforeTheUpgradeIsDeliveredExactlyOnce() {
    db.update(
        """
        INSERT INTO g_notification_outbox(challenge_id,delivery_id,payload,expires_at)
        VALUES ('3fddf0ff-0a27-0662-d40a-0662ed9fa1df','5bce9e1b-f9a4-d052-b80f-42148b6c4104',
                ?,now()+INTERVAL '5 minutes')
        """,
        SIGN_IN_PAYLOAD);

    this.mail.deliverWaiting();
    queue(new Challenge(Challenge.Flow.SIGN_IN, "alice", "first"));
    this.mail.deliverWaiting();

    assertThat(mailServer.requests()).hasSize(1);
    var request = mailServer.requests().getFirst();
    assertThat(request.deliveryId()).isEqualTo("5bce9e1b-f9a4-d052-b80f-42148b6c4104");
    assertThat(request.to()).isEqualTo(ALICE.value());
    assertThat(request.text("subject")).isEqualTo("Från Gamma");
    assertThat(request.text("body")).isEqualTo("First line\nSecond line");
    assertThat(waitingMail()).isZero();
  }

  @ParameterizedTest
  @CsvSource({
    "ACTIVATION, ddc74b6e-2a7b-77b8-4fc9-dd3ab9c4ccb6, 192645d1-eea9-e69b-2e88-944ac8f1f72a",
    "PASSWORD_RESET, 0b8e82dc-d420-1d8e-e3ed-dba5cff0f216, 247ce210-c3fb-427c-fed8-34bf944a99f2",
    "EMAIL_CHANGE, 2b5ebb79-3f44-3ce9-3146-139a3a90b6dc, b3de6386-5ffd-8a3d-06fc-ee28ecb17455",
    "REGISTRATION, 6dba8c16-07f1-3b0a-d8ef-cc6fec28f415, aa94fcb9-b075-dd0b-b48a-7223056a8b2c",
    "SIGN_IN, 3fddf0ff-0a27-0662-d40a-0662ed9fa1df, 5bce9e1b-f9a4-d052-b80f-42148b6c4104"
  })
  void aNewChallengeKeepsItsOriginalIdsAndPayloadFormat(
      Challenge.Flow flow, UUID slot, UUID delivery) {
    var challenge = new Challenge(flow, "alice", "first");
    queue(challenge);

    String payload =
        db.queryForObject(
            "SELECT payload FROM g_notification_outbox WHERE challenge_id=? AND delivery_id=?",
            String.class,
            slot,
            delivery);
    var reader = new EncryptedText(TEST_KEY, "Gamma notification payload v1");
    assertThat(this.json.readTree(reader.decrypt(delivery, payload)))
        .isEqualTo(
            this.json.readTree(
                """
                {"email":"alice@example.org","subject":"Subject","body":"Message"}
                """));

    this.mail.withdraw(challenge);
    assertThat(count("g_notification_outbox")).isZero();
  }

  @Test
  void theDailyDigestKeepsItsOriginalDeliveryId() {
    var ids = new DeliveryIds(TEST_KEY);
    assertThat(ids.digest(LocalDate.of(2026, 12, 26), ALICE))
        .isEqualTo(UUID.fromString("e61a561b-20d4-49b8-3926-7be3fa0da6a5"));
  }

  private void queue(Challenge challenge) {
    this.transactions.executeWithoutResult(transaction ->
        this.mail.sendChallenge(challenge, ALICE, "Subject", "Message", Duration.ofMinutes(5)));
  }
}
