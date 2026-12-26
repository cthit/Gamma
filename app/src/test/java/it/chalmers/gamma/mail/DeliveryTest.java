package it.chalmers.gamma.mail;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** A job hands the queued mail to the mail server and keeps trying until it is taken. */
class DeliveryTest extends GammaTest {

  private static final String ALICE = "alice@example.org";
  private static final String BRUNO = "bruno@example.org";

  private Queue queue;
  private Postman postman;

  @BeforeEach
  void takeOverTheMail() {
    queue = new Queue(db, jobs);
    postman = new Postman();
  }

  @AfterEach
  void giveItBack() {
    postman.close();
  }

  @Test
  void theMailServerGetsTheMailAsJsonWithTheKeyOfGamma() {
    queue.add(ALICE);
    var id = db.queryForObject("SELECT delivery_id FROM g_notification_outbox", UUID.class);

    jobs.deliverMail();

    assertThat(postman.requests()).hasSize(1);
    var request = postman.requests().getFirst();
    assertThat(request.method() + " " + request.path()).isEqualTo("POST /mail");
    assertThat(request.header("Authorization")).isEqualTo("pre-shared: 123abc");
    assertThat(request.header("Content-type")).isEqualTo("application/json");
    assertThat(request.id()).isEqualTo(id.toString());
    assertThat(request.mail().propertyNames())
        .containsExactlyInAnyOrder("to", "from", "subject", "body");
    assertThat(request.to()).isEqualTo(ALICE);
    assertThat(request.mail().get("from").asString()).isEqualTo("no-reply@chalmers.it");
    assertThat(request.mail().get("subject").asString()).startsWith("[Gamma] Action required: 1");
    assertThat(request.mail().get("body").asString()).startsWith("There are 1 open data deletion");
  }

  @ParameterizedTest
  @ValueSource(ints = {200, 202, 204})
  void whatTheMailServerTookIsErasedAndNeverSentAgain(int status) {
    postman.answers(status);
    queue.add(ALICE);

    jobs.deliverMail();
    queue.waitForNextAttempt();
    jobs.deliverMail();

    assertThat(postman.requests()).hasSize(1);
    assertThat(queue.waiting()).isZero();
  }

  @ParameterizedTest
  @ValueSource(ints = {302, 307, 400, 401, 429, 500, 503})
  void anyOtherAnswerIsAFailureAndTheMailStaysQueued(int status) {
    postman.answers(status);
    queue.add(ALICE);

    jobs.deliverMail();

    assertThat(postman.requests()).extracting(Postman.Request::path).containsExactly("/mail");
    assertThat(queue.waiting()).isOne();
    assertThat(mailTo(ALICE)).isEmpty();
  }

  @Test
  void aMailWithoutAnAnswerStaysQueued() {
    postman.answers(Postman.DROP);
    queue.add(ALICE);

    jobs.deliverMail();

    assertThat(queue.waiting()).isOne();
    assertThat(queue.untilNextAttempt()).isBetween(Duration.ofSeconds(1), Duration.ofSeconds(5));
  }

  @Test
  void aFailedMailIsSentAgainWithTheSameIdSoThatNobodyGetsItTwice() {
    postman.answers(503);
    queue.add(ALICE);
    jobs.deliverMail();
    postman.answers(Postman.DELIVER);
    queue.waitForNextAttempt();

    assertThat(mailTo(ALICE)).hasSize(1);
    assertThat(postman.requests()).hasSize(2);
    assertThat(postman.requests()).extracting(Postman.Request::id).containsOnly(id());
    assertThat(postman.requests().getLast().mail()).isEqualTo(postman.requests().getFirst().mail());
  }

  @ParameterizedTest
  @CsvSource({"1,5", "2,10", "3,20", "7,320", "8,640", "9,900", "30,900"})
  void theWaitGrowsWithEveryFailureUpToAQuarterOfAnHour(int attempt, int seconds) {
    postman.answers(503);
    queue.add(ALICE);
    db.update("UPDATE g_notification_outbox SET attempts=?", attempt - 1);

    jobs.deliverMail();
    jobs.deliverMail();

    assertThat(postman.requests()).hasSize(1);
    assertThat(queue.attempts()).isEqualTo(attempt);
    assertThat(queue.untilNextAttempt())
        .isBetween(Duration.ofSeconds(seconds - 2), Duration.ofSeconds(seconds));
  }

  @Test
  void aMailThatIsBeingSentIsNotTakenByAnotherWorkerForTwoMinutes() {
    var leases = new ArrayList<Duration>();
    postman.answers(request -> {
      if (postman.requests().size() > 1) return Postman.DELIVER;
      jobs.deliverMail();
      leases.add(queue.untilNextAttempt());
      return Postman.DELIVER;
    });
    queue.add(ALICE);

    assertThat(mailTo(ALICE)).hasSize(1);
    assertThat(postman.requests()).hasSize(1);
    assertThat(leases.getFirst()).isBetween(Duration.ofSeconds(115), Duration.ofMinutes(2));
  }

  @Test
  void aWorkerThatTookTooLongCannotEndTheAttemptOfAnother() {
    postman.answers(request -> {
      if (postman.requests().size() > 1) return 503;
      queue.waitForNextAttempt();
      jobs.deliverMail();
      return 200;
    });
    queue.add(ALICE);

    jobs.deliverMail();

    assertThat(postman.requests()).hasSize(2);
    assertThat(queue.waiting()).isOne();
    assertThat(queue.attempts()).isEqualTo(2);
    postman.answers(Postman.DELIVER);
    queue.waitForNextAttempt();
    assertThat(mailTo(ALICE)).hasSize(1);
  }

  @Test
  void aWorkerThatFailedTooLateDoesNotBringBackDeliveredMail() {
    postman.answers(request -> {
      if (postman.requests().size() > 1) return Postman.DELIVER;
      queue.waitForNextAttempt();
      jobs.deliverMail();
      return 503;
    });
    queue.add(ALICE);

    assertThat(mailTo(ALICE)).hasSize(1);
    assertThat(queue.waiting()).isZero();
  }

  @Test
  void workersAtTheSameTimeShareTheMailBetweenThem() {
    String[] receivers = receivers(15);
    queue.add(receivers);

    var workers = IntStream.range(0, 4).mapToObj(n -> inBackground(this::deliver)).toList();
    workers.forEach(Background::answer);

    assertThat(postman.receivers()).containsExactlyInAnyOrder(receivers);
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

    assertThat(postman.receivers())
        .containsExactly("first@example.org", "second@example.org", "third@example.org");
  }

  @Test
  void aRunSendsNoMoreThanTwentyMails() {
    queue.add(receivers(25));

    jobs.deliverMail();
    assertThat(postman.requests()).hasSize(20);
    jobs.deliverMail();

    assertThat(postman.requests()).hasSize(25);
    assertThat(queue.waiting()).isZero();
  }

  @Test
  void mailThatCannotBeSentDoesNotStopTheRest() {
    postman.answers(request -> request.to().equals(ALICE) ? 400 : Postman.DELIVER);
    queue.add(ALICE, BRUNO);

    assertThat(mailTo(BRUNO)).hasSize(1);
    assertThat(mailTo(ALICE)).isEmpty();
    assertThat(queue.waiting()).isOne();
  }

  @Test
  void aMailIsNotSentAfterItsTimeAndThenRemoved() {
    postman.answers(503);
    queue.add(ALICE);
    jobs.deliverMail();
    queue.expireAll();

    jobs.deliverMail();
    assertThat(postman.requests()).hasSize(1);
    jobs.forgetExpiredMail();

    assertThat(queue.rows()).isEmpty();
  }

  @Test
  void onlyExpiredMailIsRemoved() {
    queue.add(ALICE, BRUNO);
    String expired = postmanId(ALICE);
    db.update(
        "UPDATE g_notification_outbox SET expires_at=now() WHERE delivery_id=?::uuid", expired);

    jobs.forgetExpiredMail();

    assertThat(queue.rows())
        .hasSize(1)
        .noneMatch(row -> row.get("delivery_id").toString().equals(expired));
  }

  private String postmanId(String receiver) {
    jobs.deliverMail();
    return postman.requests().stream()
        .filter(request -> request.to().equals(receiver))
        .map(Postman.Request::id)
        .findFirst()
        .orElseThrow();
  }

  private String id() {
    return db.queryForObject("SELECT delivery_id::text FROM g_notification_outbox", String.class);
  }

  /** The id of the mail that waited shortest (DESC) or longest (ASC). */
  private UUID id(String order) {
    return db.queryForObject(
        "SELECT delivery_id FROM g_notification_outbox ORDER BY retry_after " + order + " LIMIT 1",
        UUID.class);
  }

  private Void deliver() {
    jobs.deliverMail();
    return null;
  }

  private static String[] receivers(int count) {
    return IntStream.range(0, count)
        .mapToObj(n -> "receiver%02d@example.org".formatted(n))
        .toArray(String[]::new);
  }
}
