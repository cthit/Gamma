package it.chalmers.gamma.deletion;

import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;

import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Db;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The email that reminds of the open deletion requests every day, and who gets it. It does not say
 * whose data they are about.
 */
@Service
public class DeletionMail {
  private static final Logger LOGGER = LoggerFactory.getLogger(DeletionMail.class);

  /** Something about the requests that administrators are warned of on every page. */
  public record ActionRequired(int open, int overdue, boolean noRecipients) {}

  private final Db db;
  private final DeletionRequests requests;
  private final Mail mail;
  private final String baseUrl;

  DeletionMail(
      Db db,
      DeletionRequests requests,
      Mail mail,
      @Value("${application.base-url}") String baseUrl) {
    this.db = db;
    this.requests = requests;
    this.mail = mail;
    this.baseUrl = baseUrl;
  }

  List<String> recipients() {
    return this.db
        .list("SELECT email FROM g_data_deletion_recipient", row -> row.text("email"))
        .stream()
        .sorted()
        .toList();
  }

  void addRecipient(Email email) {
    int added =
        this.db.update(
            """
            INSERT INTO g_data_deletion_recipient(email,created_at) VALUES(?,now())
            ON CONFLICT DO NOTHING
            """,
            stored(email.value()));
    if (added == 0) throw Refusal.field("email", "Already gets the email");
  }

  /** Does nothing if they do not get it. */
  void removeRecipient(String email) {
    this.db.update("DELETE FROM g_data_deletion_recipient WHERE email=?", stored(email));
  }

  private static String stored(String email) {
    return email.toLowerCase(Locale.ROOT);
  }

  public Optional<ActionRequired> actionRequired() {
    var open = this.requests.open();
    int overdue = overdue(open, DeletionRequest.today());
    boolean noRecipients = recipients().isEmpty();
    return overdue == 0 && !noRecipients
        ? Optional.empty()
        : Optional.of(new ActionRequired(open.size(), overdue, noRecipients));
  }

  private static int overdue(List<DeletionRequest> open, LocalDate today) {
    return (int) open.stream().filter(request -> request.isOverdue(today)).count();
  }

  /** To everyone or to no one, so that it can be tried again. Nobody gets it twice in a day. */
  @Scheduled(
      cron = "${application.data-deletion.digest-cron}",
      zone = "${application.data-deletion.digest-zone}")
  @Transactional
  public void send() {
    var open = this.requests.open();
    if (open.isEmpty()) return;
    var recipients = recipients();
    if (recipients.isEmpty()) {
      LOGGER.warn(
          "There are {} open data deletion requests, but no one is set to get the daily email"
              + " about them. Add a recipient at {}/data-deletion",
          open.size(),
          this.baseUrl);
      return;
    }
    var today = DeletionRequest.today();
    String subject = subject(open, overdue(open, today));
    String body = body(open, overdue(open, today), today);
    int sent = 0;
    for (String recipient : recipients) {
      if (this.mail.sendDigest(new Email(recipient), subject, body)) sent++;
    }
    LOGGER.info(
        "Queued the data deletion email about {} open requests to {} of {} recipients",
        open.size(),
        sent,
        recipients.size());
  }

  private static String subject(List<DeletionRequest> open, int overdue) {
    if (overdue > 0) {
      return "[Gamma] ACTION REQUIRED: %d overdue data deletion %s"
          .formatted(overdue, requests(overdue));
    }
    return "[Gamma] Action required: %d data deletion %s, the next deadline is %s"
        .formatted(open.size(), requests(open.size()), open.getFirst().deadline());
  }

  private String body(List<DeletionRequest> open, int overdue, LocalDate today) {
    var body = new StringBuilder();
    body.append("There are %d open data deletion requests in Gamma.\n\n".formatted(open.size()));
    if (overdue > 0) {
      body.append(
          "%d of them are OVERDUE. Their deadline has passed, handle them as soon as possible.\n\n"
              .formatted(overdue));
    }
    body.append(
        """
        A user has deleted their account, or retracted their approval of an official client. \
        Erase data without undue delay where erasure applies. Respond to the user within one month. \
        The dates below are internal response targets, not permission to delay erasure. Escalate \
        exceptions or extensions to ita@chalmers.it before the response deadline. Verify erasure \
        with the official client before clearing a request. Reapproval does not cancel the request. \
        Do not clear a request just because it is old, or because a client cannot be reached.

        Deadlines:
        """);
    open.stream()
        .collect(groupingBy(DeletionRequest::deadline, TreeMap::new, counting()))
        .forEach((deadline, count) ->
            body.append(
                "- %s: %d %s, %s\n"
                    .formatted(deadline, count, requests(count), timeLeft(today, deadline))));
    body.append(
        """

        Handle the requests here:
        %s/data-deletion

        This email is sent every day until all requests are cleared.
        """
            .formatted(this.baseUrl));
    return body.toString();
  }

  private static String timeLeft(LocalDate today, LocalDate deadline) {
    long days = ChronoUnit.DAYS.between(today, deadline);
    if (days < 0) return "OVERDUE by %d %s".formatted(-days, -days == 1 ? "day" : "days");
    if (days == 0) return "due today";
    return "%d %s left".formatted(days, days == 1 ? "day" : "days");
  }

  private static String requests(long count) {
    return count == 1 ? "request" : "requests";
  }
}
