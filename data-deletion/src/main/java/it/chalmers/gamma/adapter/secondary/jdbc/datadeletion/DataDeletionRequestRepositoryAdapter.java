package it.chalmers.gamma.adapter.secondary.jdbc.datadeletion;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionReason;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequest;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestId;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class DataDeletionRequestRepositoryAdapter implements DataDeletionRequestRepository {
  private final JdbcTemplate db;

  public DataDeletionRequestRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public void create(UserId user, ClientUid client, PrettyName name, DataDeletionReason reason) {
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,cid,client_uid,client_name,reason,created_at)
        SELECT ?,u.user_id,u.cid,?,?,?,clock_timestamp() FROM g_public_profile u WHERE u.user_id=?
        """,
        DataDeletionRequestId.generate().value(),
        client.value(),
        name.value(),
        reason.name(),
        user.value());
  }

  private List<DataDeletionRequest> requests(String filter, Object... params) {
    return db.query(
        "SELECT * FROM g_data_deletion_request WHERE " + filter,
        (r, n) ->
            new DataDeletionRequest(
                new DataDeletionRequestId(uuid(r, "data_deletion_request_id")),
                new UserId(uuid(r, "user_id")),
                new ClientUid(uuid(r, "client_uid")),
                Optional.ofNullable(r.getString("cid")).map(Cid::new).orElse(null),
                Optional.ofNullable(r.getString("client_name")).map(PrettyName::new).orElse(null),
                DataDeletionReason.valueOf(r.getString("reason")),
                instant(r, "created_at"),
                instant(r, "re_approved_at"),
                Optional.ofNullable(uuid(r, "cleared_by")).map(UserId::new).orElse(null),
                instant(r, "cleared_at")),
        params);
  }

  @Override
  public List<DataDeletionRequest> getAllOpen() {
    return requests("cleared_at IS NULL");
  }

  @Override
  public List<DataDeletionRequest> getAllCleared() {
    return requests("cleared_at IS NOT NULL");
  }

  @Override
  public List<DataDeletionRequest> getOpenFor(UserId user) {
    return requests("cleared_at IS NULL AND user_id=?", user.value());
  }

  @Override
  public boolean hasClearedFor(UserId user) {
    return exists(
        db,
        "SELECT 1 FROM g_data_deletion_request WHERE cleared_at IS NOT NULL AND user_id=?",
        user.value());
  }

  @Override
  public void clear(DataDeletionRequestId id, UserId by)
      throws RequestNotFoundException, AlreadyClearedException {
    if (db.update(
            """
            UPDATE g_data_deletion_request SET cid=NULL,client_name=NULL,cleared_by=?,cleared_at=clock_timestamp()
            WHERE data_deletion_request_id=? AND cleared_at IS NULL
            """,
            by.value(),
            id.value())
        == 1) return;
    if (exists(
        db, "SELECT 1 FROM g_data_deletion_request WHERE data_deletion_request_id=?", id.value()))
      throw new AlreadyClearedException();
    throw new RequestNotFoundException();
  }

  @Override
  public void markReApproved(UserId user, ClientUid client) {
    db.update(
        """
        UPDATE g_data_deletion_request SET re_approved_at=clock_timestamp()
        WHERE user_id=? AND client_uid=? AND cleared_at IS NULL AND re_approved_at IS NULL
        """,
        user.value(),
        client.value());
  }

  @Override
  public int removeClearedBefore(Instant before) {
    return db.update("DELETE FROM g_data_deletion_request WHERE cleared_at<?", timestamp(before));
  }
}
