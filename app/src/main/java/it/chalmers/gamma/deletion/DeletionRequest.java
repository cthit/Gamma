package it.chalmers.gamma.deletion;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.platform.db.Row;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record DeletionRequest(
    UUID id,
    UUID userId,
    UUID clientUid,
    @Nullable Cid cid,
    @Nullable String clientName,
    Reason reason,
    LocalDate createdOn,
    @Nullable LocalDate reApprovedOn,
    @Nullable UserId clearedBy,
    @Nullable LocalDate clearedOn) {

  enum Reason {
    ACCOUNT_DELETED,
    APPROVAL_REVOKED
  }

  private static final ZoneId ZONE = ZoneId.of("Europe/Stockholm");

  static final String COLUMNS =
      """
      data_deletion_request_id,user_id,client_uid,cid,client_name,reason,
      created_at,re_approved_at,cleared_by,cleared_at
      """;

  static DeletionRequest read(Row row) {
    var cid = row.text("cid");
    var clearedBy = row.uuid("cleared_by");
    return new DeletionRequest(
        row.uuid("data_deletion_request_id"),
        row.uuid("user_id"),
        row.uuid("client_uid"),
        cid == null ? null : new Cid(cid),
        row.text("client_name"),
        row.one(Reason.class, "reason"),
        day(row.time("created_at")),
        day(row.time("re_approved_at")),
        clearedBy == null ? null : new UserId(clearedBy),
        day(row.time("cleared_at")));
  }

  private static LocalDate day(@Nullable Instant time) {
    return time == null ? null : LocalDate.ofInstant(time, ZONE);
  }

  static LocalDate today() {
    return LocalDate.now(ZONE);
  }

  LocalDate deadline() {
    return deadline(this.createdOn);
  }

  private static LocalDate deadline(LocalDate created) {
    return created.plusMonths(1);
  }

  static Instant overdueBefore(LocalDate today) {
    var monthAgo = today.minusMonths(1);
    var firstOnTime = deadline(monthAgo).isBefore(today) ? monthAgo.plusDays(1) : monthAgo;
    return firstOnTime.atStartOfDay(ZONE).toInstant();
  }

  boolean isOverdue(LocalDate today) {
    return today.isAfter(deadline());
  }

  int daysLeft(LocalDate today) {
    return Math.toIntExact(ChronoUnit.DAYS.between(today, deadline()));
  }
}
