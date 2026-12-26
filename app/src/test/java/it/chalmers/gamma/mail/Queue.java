package it.chalmers.gamma.mail;

import it.chalmers.gamma.testing.Jobs;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/** The mail that waits in the database until the mail server has taken it. */
record Queue(JdbcTemplate db, Jobs jobs) {

  /** Queues one mail to each, the way the daily email about data deletion does. */
  void add(String... receivers) {
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
        VALUES(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'alice','Client','ACCOUNT_DELETED',now())
        """);
    for (String receiver : receivers) {
      db.update(
          "INSERT INTO g_data_deletion_recipient(email,created_at) VALUES(?,now())", receiver);
    }
    jobs.sendDataDeletionDigest();
  }

  int waiting() {
    return db.queryForObject(
        "SELECT count(*) FROM g_notification_outbox WHERE payload IS NOT NULL", Integer.class);
  }

  int attempts() {
    return db.queryForObject("SELECT attempts FROM g_notification_outbox", Integer.class);
  }

  int attempts(String payload) {
    return db.queryForObject(
        "SELECT attempts FROM g_notification_outbox WHERE payload=?", Integer.class, payload);
  }

  /** How long until the only mail is tried again, to the nearest second. */
  Duration untilNextAttempt() {
    return seconds("retry_after");
  }

  /** How long the only mail is still worth sending. */
  Duration lifetime() {
    return seconds("expires_at");
  }

  private Duration seconds(String column) {
    return Duration.ofSeconds(
        db.queryForObject(
            "SELECT round(extract(epoch FROM "
                + column
                + "-clock_timestamp())) FROM g_notification_outbox WHERE payload IS NOT NULL",
            Long.class));
  }

  /** Lets the time pass until everything that waits may be tried again. */
  void waitForNextAttempt() {
    db.update("UPDATE g_notification_outbox SET retry_after=now()");
  }

  void expireAll() {
    db.update("UPDATE g_notification_outbox SET expires_at=now(),retry_after=now()");
  }

  List<Map<String, Object>> rows() {
    return db.queryForList("SELECT * FROM g_notification_outbox ORDER BY delivery_id");
  }
}
