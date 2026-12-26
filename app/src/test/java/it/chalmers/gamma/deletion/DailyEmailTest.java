package it.chalmers.gamma.deletion;

import static it.chalmers.gamma.deletion.Requests.daysAgo;
import static it.chalmers.gamma.deletion.Requests.today;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Mailbox.Mail;
import it.chalmers.gamma.testing.StoredMasterSecret;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import javax.crypto.Mac;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The email that reminds of open data deletion requests every day. */
class DailyEmailTest extends GammaTest {

  private static final String FIRST = "first@example.org";
  private static final String SECOND = "second@example.org";

  private Requests requests;

  @BeforeEach
  void requests() {
    requests = new Requests(db);
  }

  @Test
  void theEmailSaysWhatIsLeftAndUntilWhen() {
    recipient(FIRST);
    requests.open(daysAgo(1));
    requests.open(daysAgo(1));
    requests.open(daysAgo(2));

    var mail = digest();

    var next = daysAgo(2).plusMonths(1);
    var last = daysAgo(1).plusMonths(1);
    boolean onOneDay = next.equals(last);
    assertThat(mail.from()).isEqualTo("no-reply@chalmers.it");
    assertThat(mail.subject())
        .isEqualTo(
            "[Gamma] Action required: 3 data deletion requests, the next deadline is " + next);
    assertThat(mail.body())
        .isEqualTo(
            """
            There are 3 open data deletion requests in Gamma.

            A user has deleted their account, or retracted their approval of an official client. \
            Erase data without undue delay where erasure applies. Respond to the user within one month. \
            The dates below are internal response targets, not permission to delay erasure. Escalate \
            exceptions or extensions to ita@chalmers.it before the response deadline. Verify erasure \
            with the official client before clearing a request. Reapproval does not cancel the request. \
            Do not clear a request just because it is old, or because a client cannot be reached.

            Deadlines:
            %s
            Handle the requests here:
            http://localhost:8081/data-deletion

            This email is sent every day until all requests are cleared.
            """
                .formatted(
                    onOneDay
                        ? line(next, "3 requests")
                        : line(next, "1 request") + line(last, "2 requests")));
  }

  private static String line(LocalDate deadline, String requests) {
    long days = ChronoUnit.DAYS.between(today(), deadline);
    return "- %s: %s, %d days left\n".formatted(deadline, requests, days);
  }

  @Test
  void overdueRequestsComeFirstInTheEmail() {
    recipient(FIRST);
    requests.open(daysAgo(45));
    requests.open(daysAgo(1));

    var mail = digest();

    var deadline = daysAgo(45).plusMonths(1);
    long days = ChronoUnit.DAYS.between(deadline, today());
    assertThat(mail.subject())
        .isEqualTo("[Gamma] ACTION REQUIRED: 1 overdue data deletion request");
    assertThat(mail.body())
        .startsWith(
            """
            There are 2 open data deletion requests in Gamma.

            1 of them are OVERDUE. Their deadline has passed, handle them as soon as possible.

            """)
        .contains(
            """
            Deadlines:
            - %s: 1 request, OVERDUE by %d days
            - %s: 1 request,\
            """
                .formatted(deadline, days, daysAgo(1).plusMonths(1)));
  }

  @Test
  void severalOverdueRequestsAreCounted() {
    recipient(FIRST);
    requests.open(daysAgo(45));
    requests.open(daysAgo(46));

    assertThat(digest().subject())
        .isEqualTo("[Gamma] ACTION REQUIRED: 2 overdue data deletion requests");
  }

  @ParameterizedTest
  @ValueSource(ints = {-2, -1, 0, 1, 2})
  void theDaysAroundTheDeadlineAreSaidInWords(int daysLeft) {
    recipient(FIRST);
    var created = today().plusDays(daysLeft).minusMonths(1);
    requests.open(created);

    String body = digest().body();

    var deadline = created.plusMonths(1);
    assertThat(body)
        .contains(
            "- " + deadline + ": 1 request, " + words(ChronoUnit.DAYS.between(today(), deadline)));
  }

  /** At the end of a long month the deadline may be a few days earlier than asked for. */
  private static String words(long daysLeft) {
    return switch ((int) daysLeft) {
      case -1 -> "OVERDUE by 1 day\n";
      case 0 -> "due today\n";
      case 1 -> "1 day left\n";
      default -> daysLeft < 0 ? "OVERDUE by " + -daysLeft + " days\n" : daysLeft + " days left\n";
    };
  }

  @Test
  void theEmailDoesNotSayWhoseDataItIsOrWhere() {
    recipient(FIRST);
    var id = requests.open(daysAgo(1), "alice", "Secret client");
    String user =
        db.queryForObject(
            "SELECT user_id::text FROM g_data_deletion_request WHERE data_deletion_request_id=?",
            String.class,
            id);

    var mail = digest();

    assertThat(mail.subject() + mail.body()).doesNotContain("alice", "Secret client", user);
  }

  @Test
  void aRequestWhoseUserApprovedAgainIsStillInTheEmailButNotAClearedOne() {
    recipient(FIRST);
    requests.open(daysAgo(1));
    db.update("UPDATE g_data_deletion_request SET re_approved_at=now()");
    requests.cleared(1, null);

    assertThat(digest().subject()).contains("1 data deletion request,");
  }

  @Test
  void everyRecipientGetsTheSameEmail() {
    recipient(SECOND);
    recipient(FIRST);
    requests.open(daysAgo(1));

    jobs.sendDataDeletionDigest();

    var first = lastMailTo(FIRST);
    var second = lastMailTo(SECOND);
    assertThat(first.subject()).isEqualTo(second.subject());
    assertThat(first.body()).isEqualTo(second.body());
    assertThat(first.deliveryId()).isNotEqualTo(second.deliveryId());
  }

  @Test
  void nothingIsSentWhenNothingIsOpen() {
    recipient(FIRST);
    requests.cleared(1, null);

    jobs.sendDataDeletionDigest();

    assertThat(queued()).isZero();
  }

  @Test
  void nothingIsSentWhenNobodyIsToGetIt() {
    requests.open(daysAgo(1));

    jobs.sendDataDeletionDigest();

    assertThat(queued()).isZero();
  }

  @Test
  void theEmailIsSentOnceADayHoweverOftenTheJobRuns() {
    recipient(FIRST);
    requests.open(daysAgo(1));

    jobs.sendDataDeletionDigest();
    jobs.sendDataDeletionDigest();
    assertThat(mailTo(FIRST)).hasSize(1);
    jobs.sendDataDeletionDigest();

    assertThat(mailTo(FIRST)).hasSize(1);
  }

  @Test
  void someoneAddedLaterThatDayStillGetsIt() {
    recipient(FIRST);
    requests.open(daysAgo(1));
    jobs.sendDataDeletionDigest();
    recipient(SECOND);

    jobs.sendDataDeletionDigest();

    assertThat(mailTo(FIRST)).hasSize(1);
    assertThat(mailTo(SECOND)).hasSize(1);
  }

  @Test
  void theMailServerRecognisesTheEmailOfADayEvenIfGammaForgotIt() {
    recipient(FIRST);
    requests.open(daysAgo(1));
    String id = digest().deliveryId();
    db.update("DELETE FROM g_notification_outbox");

    assertThat(digest().deliveryId()).isEqualTo(id);
  }

  /**
   * The mail of yesterday is still in the queue when the next is sent, so that has to have another
   * id. After an upgrade it is still the same, or the mail of that day would be sent twice.
   */
  @Test
  void theEmailOfEveryDayHasItsOwnId() throws GeneralSecurityException {
    recipient(FIRST);
    requests.open(daysAgo(1));

    assertThat(digest().deliveryId()).isEqualTo(idOf(today() + "|" + FIRST));
  }

  private String idOf(String mail) throws GeneralSecurityException {
    var mac = Mac.getInstance("HmacSHA256");
    mac.init(StoredMasterSecret.of(db).key("Gamma daily digest id v1", "HmacSHA256"));
    var bytes = ByteBuffer.wrap(mac.doFinal(mail.getBytes(StandardCharsets.UTF_8)));
    return new UUID(bytes.getLong(), bytes.getLong()).toString();
  }

  @Test
  void whenOneEmailCannotBeQueuedNoneIsAndAllAreSentTheNextTime() {
    recipient(FIRST);
    recipient(SECOND);
    requests.open(daysAgo(1));
    db.execute(
        """
        CREATE FUNCTION only_one_mail() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
          IF (SELECT count(*) FROM g_notification_outbox) > 1 THEN RAISE EXCEPTION 'full'; END IF;
          RETURN NULL;
        END $$
        """);
    db.execute(
        "CREATE TRIGGER only_one_mail AFTER INSERT ON g_notification_outbox FOR EACH ROW EXECUTE FUNCTION only_one_mail()");
    try {
      assertThatThrownBy(() -> jobs.sendDataDeletionDigest()).hasStackTraceContaining("full");
    } finally {
      db.execute("DROP FUNCTION only_one_mail CASCADE");
    }

    assertThat(queued()).isZero();
    jobs.sendDataDeletionDigest();
    assertThat(mailTo(FIRST)).hasSize(1);
    assertThat(mailTo(SECOND)).hasSize(1);
  }

  private Mail digest() {
    jobs.sendDataDeletionDigest();
    return lastMailTo(FIRST);
  }

  private void recipient(String email) {
    db.update("INSERT INTO g_data_deletion_recipient(email,created_at) VALUES(?,now())", email);
  }

  private int queued() {
    return count("g_notification_outbox");
  }
}
