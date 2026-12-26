package it.chalmers.gamma.deletion;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Data deletion requests that were made at another time. */
record Requests(JdbcTemplate db) {

  static final ZoneId STOCKHOLM = ZoneId.of("Europe/Stockholm");

  static LocalDate today() {
    return LocalDate.now(STOCKHOLM);
  }

  static LocalDate daysAgo(int days) {
    return today().minusDays(days);
  }

  UUID open(LocalDate created) {
    return open(created, "private", "Secret client");
  }

  /** Made at noon in Stockholm. */
  UUID open(LocalDate created, String cid, String client) {
    return open(created.atTime(12, 0).atZone(STOCKHOLM).toInstant(), cid, client);
  }

  UUID open(Instant created, String cid, String client) {
    var id = UUID.randomUUID();
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
        VALUES(?,gen_random_uuid(),gen_random_uuid(),?,?,'APPROVAL_REVOKED',?)
        """,
        id,
        cid,
        client,
        created.atOffset(ZoneOffset.UTC).toLocalDateTime());
    return id;
  }

  /** What was cleared last was made first, so that the one order is not taken for the other. */
  UUID cleared(int daysAgo, UUID by) {
    var id = open(daysAgo(800 - daysAgo));
    db.update(
        """
        UPDATE g_data_deletion_request
        SET cid=NULL,client_name=NULL,cleared_by=?,cleared_at=now()-? * INTERVAL '1 day'
        WHERE data_deletion_request_id=?
        """,
        by,
        daysAgo,
        id);
    return id;
  }
}
