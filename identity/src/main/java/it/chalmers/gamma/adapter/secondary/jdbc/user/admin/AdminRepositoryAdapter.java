package it.chalmers.gamma.adapter.secondary.jdbc.user.admin;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.user.domain.AccountStatus;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class AdminRepositoryAdapter implements AdminRepository {
  private final JdbcTemplate db;
  private final AccountStatus status;

  public AdminRepositoryAdapter(JdbcTemplate db, AccountStatus status) {
    this.db = db;
    this.status = status;
  }

  private static final String USABLE =
      """
      SELECT count(*) FROM g_admin_user a JOIN g_user u USING(user_id)
      WHERE u.locked IS NOT TRUE AND EXISTS (
       SELECT 1 FROM g_passkey_holder e
       WHERE e.name=cast(a.user_id AS varchar))
      """;

  @Override
  public boolean hasAdminOrPendingRecovery() {
    return exists(db, "SELECT 1 FROM g_admin_user UNION ALL SELECT 1 FROM g_admin_recovery");
  }

  @Override
  public boolean isAdmin(UserId id) {
    return exists(db, "SELECT 1 FROM g_admin_user WHERE user_id=?", id.value());
  }

  @Override
  public boolean lockActiveAdmin(UserId id) {
    return exists(
        db,
        "SELECT 1 FROM g_admin_user JOIN g_user u USING(user_id) WHERE locked IS NOT TRUE AND user_id=? FOR NO KEY UPDATE OF u",
        id.value());
  }

  @Override
  public void setAdmin(UserId id, boolean admin) {
    status.lockSignInMethods(id);
    if (!admin) {
      db.update("DELETE FROM g_admin_user WHERE user_id=?", id.value());
    } else {
      db.update(
          "INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING",
          id.value());
    }
  }

  @Override
  public List<UserId> getAll() {
    return db.query("SELECT user_id FROM g_admin_user", (r, n) -> new UserId(uuid(r, "user_id")));
  }

  @Override
  public void lockAdminChanges() {
    db.execute("SELECT pg_advisory_xact_lock(7102463)");
  }

  @Override
  public long countUsableAdmins() {
    return db.queryForObject(USABLE, Long.class);
  }

  @Override
  public long countUsableAdminsOtherThan(UserId id) {
    return db.queryForObject(USABLE + " AND a.user_id<>?", Long.class, id.value());
  }
}
