package it.chalmers.gamma.deletion;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.deletion.DeletionRequest.Reason;
import it.chalmers.gamma.platform.db.Db;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * The requests to official clients to delete data, for administrators to pass on.
 *
 * <p>People ask the owner of an unofficial client themselves, see {@link DataHolders}.
 */
@Service
public class DeletionRequests {
  private static final Logger LOGGER = LoggerFactory.getLogger(DeletionRequests.class);
  private static final int DAYS_TO_KEEP_CLEARED = 365;

  private static final String SELECT =
      "SELECT " + DeletionRequest.COLUMNS + " FROM g_data_deletion_request";

  /** One for each official client that a person has approved. */
  private static final String RECORD_APPROVED_OFFICIAL_CLIENTS =
      """
      INSERT INTO g_data_deletion_request(
        data_deletion_request_id,user_id,cid,client_uid,client_name,reason,created_at)
      SELECT gen_random_uuid(),u.user_id,u.cid,c.client_uid,c.pretty_name,?,clock_timestamp()
      FROM g_consent_contact a
      JOIN g_client_summary c USING(client_uid)
      JOIN g_public_profile u USING(user_id)
      WHERE a.user_id=? AND a.approved AND c.official
      """;

  private final Db db;

  DeletionRequests(Db db) {
    this.db = db;
  }

  /** Before the account is deleted, as its approvals are then deleted too. */
  public void recordBeforeAccountDeletion(UserId user) {
    this.db.update(RECORD_APPROVED_OFFICIAL_CLIENTS, Reason.ACCOUNT_DELETED, user);
  }

  /** Before the approval is deleted. */
  public void recordBeforeApprovalRemoval(UserId user, ClientUid client) {
    this.db.update(
        RECORD_APPROVED_OFFICIAL_CLIENTS + " AND c.client_uid=?",
        Reason.APPROVAL_REVOKED,
        user,
        client);
  }

  /** The client must still delete the data from before, so this is only noted. */
  public void recordReApproval(UserId user, ClientUid client) {
    this.db.update(
        """
        UPDATE g_data_deletion_request SET re_approved_at=clock_timestamp()
        WHERE user_id=? AND client_uid=? AND cleared_at IS NULL AND re_approved_at IS NULL
        """,
        user,
        client);
  }

  /** Oldest first. */
  List<DeletionRequest> open() {
    return this.db.list(
        SELECT + " WHERE cleared_at IS NULL ORDER BY created_at", DeletionRequest::read);
  }

  /** Last cleared first. */
  List<DeletionRequest> cleared() {
    return this.db.list(
        SELECT + " WHERE cleared_at IS NOT NULL ORDER BY cleared_at DESC", DeletionRequest::read);
  }

  /** Whether there are cleared requests about this person, which are kept for a while. */
  public boolean hasClearedFor(UserId user) {
    return this.db.exists(
        "SELECT 1 FROM g_data_deletion_request WHERE cleared_at IS NOT NULL AND user_id=?", user);
  }

  /** Does nothing if someone else already cleared it, so that the first one is remembered. */
  void clear(UUID id) {
    this.db.update(
        """
        UPDATE g_data_deletion_request SET cid=NULL,client_name=NULL,cleared_by=?,
               cleared_at=clock_timestamp()
        WHERE data_deletion_request_id=? AND cleared_at IS NULL
        """,
        Caller.me(),
        id);
  }

  @Scheduled(cron = "0 0 3 * * *", zone = "Europe/Stockholm")
  public void removeOldCleared() {
    int removed =
        this.db.update(
            "DELETE FROM g_data_deletion_request WHERE cleared_at<?",
            Instant.now().minus(DAYS_TO_KEEP_CLEARED, ChronoUnit.DAYS));
    if (removed > 0) {
      LOGGER.info("Removed {} data deletion requests that were cleared over a year ago", removed);
    }
  }
}
