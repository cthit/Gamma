package it.chalmers.gamma.mail;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Mailbox;
import java.time.Duration;
import java.util.ArrayList;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DeliveryTest extends GammaTest {

  private static final String ALICE = "alice@example.org";
  private static final String BRUNO = "bruno@example.org";

  private Queue queue;

  @BeforeEach
  void queue() {
    queue = new Queue(db, jobs);
  }

  @Test
  void theMailServerGetsTheMailAsJsonWithTheKeyOfGamma() {
    queue.add(ALICE);
    var id = db.queryForObject("SELECT delivery_id FROM g_notification_outbox", UUID.class);

    jobs.deliverMail();

    assertThat(mailServer.requests()).hasSize(1);
    var request = mailServer.requests().getFirst();
    assertThat(request.method() + " " + request.path()).isEqualTo("POST /mail");
    assertThat(request.header("Authorization")).isEqualTo("pre-shared: 123abc");
    assertThat(request.header("Content-type")).isEqualTo("application/json");
    assertThat(request.deliveryId()).isEqualTo(id.toString());
    assertThat(request.json().propertyNames())
        .containsExactlyInAnyOrder("to", "from", "subject", "body");
    assertThat(request.to()).isEqualTo(ALICE);
    assertThat(request.text("from")).isEqualTo("no-reply@chalmers.it");
    assertThat(request.text("subject")).startsWith("[Gamma] Action required: 1");
    assertThat(request.text("body")).startsWith("There are 1 open data deletion");
  }

  @ParameterizedTest
  @ValueSource(ints = {200, 202, 204})
  void whatTheMailServerTookIsErasedAndNeverSentAgain(int status) {
    mailServer.answers(status);
    queue.add(ALICE);

    jobs.deliverMail();
    queue.waitForNextAttempt();
    jobs.deliverMail();

    assertThat(mailServer.requests()).hasSize(1);
    assertThat(waitingMail()).isZero();
  }

  @ParameterizedTest
  @ValueSource(ints = {302, 307, 400, 401, 429, 500, 503})
  void anyOtherAnswerIsAFailureAndTheMailStaysQueued(int status) {
    mailServer.answers(status);
    queue.add(ALICE);

    jobs.deliverMail();

    assertThat(mailServer.requests()).extracting(Mailbox.Request::path).containsExactly("/mail");
    assertThat(waitingMail()).isOne();
    assertThat(mailTo(ALICE)).isEmpty();
  }

  @Test
  void aMailWithoutAnAnswerStaysQueued() {
    mailServer.answers(Mailbox.DROP);
    queue.add(ALICE);

    jobs.deliverMail();

    assertThat(waitingMail()).isOne();
    assertThat(queue.untilNextAttempt()).isBetween(Duration.ofSeconds(1), Duration.ofSeconds(5));
  }

  @Test
  void aFailedMailIsSentAgainWithTheSameIdSoThatNobodyGetsItTwice() {
    mailServer.answers(503);
    queue.add(ALICE);
    jobs.deliverMail();
    mailServer.answers(200);
    queue.waitForNextAttempt();

    assertThat(mailTo(ALICE)).hasSize(1);
    assertThat(mailServer.requests()).hasSize(2);
    assertThat(mailServer.requests()).extracting(Mailbox.Request::deliveryId).containsOnly(id());
    assertThat(mailServer.requests().getLast().json())
        .isEqualTo(mailServer.requests().getFirst().json());
  }

  @ParameterizedTest
  @CsvSource({"1,5", "2,10", "3,20", "7,320", "8,640", "9,900", "30,900"})
  void theWaitGrowsWithEveryFailureUpToAQuarterOfAnHour(int attempt, int seconds) {
    mailServer.answers(503);
    queue.add(ALICE);
    db.update("UPDATE g_notification_outbox SET attempts=?", attempt - 1);

    jobs.deliverMail();
    jobs.deliverMail();

    assertThat(mailServer.requests()).hasSize(1);
    assertThat(queue.attempts()).isEqualTo(attempt);
    assertThat(queue.untilNextAttempt())
        .isBetween(Duration.ofSeconds(seconds - 2), Duration.ofSeconds(seconds));
  }

  @Test
  void aMailThatIsBeingSentIsNotTakenByAnotherWorkerForTwoMinutes() {
    var leases = new ArrayList<Duration>();
    mailServer.answers(request -> {
      if (mailServer.requests().size() > 1) return 200;
      jobs.deliverMail();
      leases.add(queue.untilNextAttempt());
      return 200;
    });
    queue.add(ALICE);

    assertThat(mailTo(ALICE)).hasSize(1);
    assertThat(mailServer.requests()).hasSize(1);
    assertThat(leases.getFirst()).isBetween(Duration.ofSeconds(115), Duration.ofMinutes(2));
  }

  @Test
  void aWorkerThatTookTooLongCannotEndTheAttemptOfAnother() {
    mailServer.answers(request -> {
      if (mailServer.requests().size() > 1) return 503;
      queue.waitForNextAttempt();
      jobs.deliverMail();
      return 200;
    });
    queue.add(ALICE);

    jobs.deliverMail();

    assertThat(mailServer.requests()).hasSize(2);
    assertThat(waitingMail()).isOne();
    assertThat(queue.attempts()).isEqualTo(2);
    mailServer.answers(200);
    queue.waitForNextAttempt();
    assertThat(mailTo(ALICE)).hasSize(2).extracting(Mailbox.Mail::deliveryId).containsOnly(id());
    assertThat(waitingMail()).isZero();
  }

  @Test
  void aWorkerThatFailedTooLateDoesNotBringBackDeliveredMail() {
    mailServer.answers(request -> {
      if (mailServer.requests().size() > 1) return 200;
      queue.waitForNextAttempt();
      jobs.deliverMail();
      return 503;
    });
    queue.add(ALICE);

    assertThat(mailTo(ALICE)).hasSize(1);
    assertThat(waitingMail()).isZero();
  }

  @Test
  void workersAtTheSameTimeShareTheMailBetweenThem() {
    String[] receivers = receivers(15);
    queue.add(receivers);

    var workers = IntStream.range(0, 4).mapToObj(n -> inBackground(jobs::deliverMail)).toList();
    workers.forEach(Background::answer);

    assertThat(mailServer.receivers()).containsExactlyInAnyOrder(receivers);
  }

  @Test
  void theMailThatShouldHaveBeenSentFirstIsSentFirst() {
    queue.add("third@example.org");
    db.update("UPDATE g_notification_outbox SET retry_after=now()-INTERVAL '1 minute'");
    var third = id("DESC");
    queue.add("first@example.org");
    db.update(
        "UPDATE g_notification_outbox SET retry_after=now()-INTERVAL '3 minutes' WHERE delivery_id<>?",
        third);
    var first = id("ASC");
    queue.add("second@example.org");
    db.update(
        "UPDATE g_notification_outbox SET retry_after=now()-INTERVAL '2 minutes' WHERE delivery_id NOT IN (?,?)",
        third,
        first);

    jobs.deliverMail();

    assertThat(mailServer.receivers())
        .containsExactly("first@example.org", "second@example.org", "third@example.org");
  }

  @Test
  void aRunSendsNoMoreThanTwentyMails() {
    queue.add(receivers(25));

    jobs.deliverMail();
    assertThat(mailServer.requests()).hasSize(20);
    jobs.deliverMail();

    assertThat(mailServer.requests()).hasSize(25);
    assertThat(waitingMail()).isZero();
  }

  @Test
  void mailThatCannotBeSentDoesNotStopTheRest() {
    mailServer.answers(request -> request.to().equals(ALICE) ? 400 : 200);
    queue.add(ALICE, BRUNO);

    assertThat(mailTo(BRUNO)).hasSize(1);
    assertThat(mailTo(ALICE)).isEmpty();
    assertThat(waitingMail()).isOne();
  }

  @Test
  void aMailIsNotSentAfterItsTimeAndThenRemoved() {
    mailServer.answers(503);
    queue.add(ALICE);
    jobs.deliverMail();
    queue.expireAll();

    jobs.deliverMail();
    assertThat(mailServer.requests()).hasSize(1);
    jobs.forgetExpiredMail();

    assertThat(queue.rows()).isEmpty();
  }

  @Test
  void busyMailIsLeftForTheNextRunWithoutHoldingUpOtherExpiredMail() {
    queue.add(ALICE, BRUNO);
    queue.expireAll();
    var busy = id("ASC");

    try (var _ = hold("SELECT 1 FROM g_notification_outbox WHERE delivery_id=? FOR UPDATE", busy)) {
      inBackground(jobs::forgetExpiredMail).answer();
      assertThat(queue.rows()).extracting(row -> row.get("delivery_id")).containsExactly(busy);
    }

    jobs.forgetExpiredMail();

    assertThat(queue.rows()).isEmpty();
  }

  @Test
  void onlyExpiredMailIsRemoved() {
    queue.add(ALICE, BRUNO);
    String expired = idOfMailTo(ALICE);
    db.update(
        "UPDATE g_notification_outbox SET expires_at=now() WHERE delivery_id=?::uuid", expired);

    jobs.forgetExpiredMail();

    assertThat(queue.rows())
        .hasSize(1)
        .noneMatch(row -> row.get("delivery_id").toString().equals(expired));
  }

  private String idOfMailTo(String receiver) {
    jobs.deliverMail();
    return mailServer.requests().stream()
        .filter(request -> request.to().equals(receiver))
        .map(Mailbox.Request::deliveryId)
        .findFirst()
        .orElseThrow();
  }

  private String id() {
    return db.queryForObject("SELECT delivery_id::text FROM g_notification_outbox", String.class);
  }

  private UUID id(String order) {
    return db.queryForObject(
        "SELECT delivery_id FROM g_notification_outbox ORDER BY retry_after " + order + " LIMIT 1",
        UUID.class);
  }

  private static String[] receivers(int count) {
    return IntStream.range(0, count)
        .mapToObj(n -> "receiver%02d@example.org".formatted(n))
        .toArray(String[]::new);
  }
}
