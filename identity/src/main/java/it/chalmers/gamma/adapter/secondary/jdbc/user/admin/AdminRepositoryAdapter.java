package it.chalmers.gamma.adapter.secondary.jdbc.user.admin;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class AdminRepositoryAdapter implements AdminRepository {
  private final JdbcTemplate db;
  private final UserRepository users;
  private final RecoveryKeyRepository recoveryKeys;

  public AdminRepositoryAdapter(
      JdbcTemplate db, UserRepository users, RecoveryKeyRepository recoveryKeys) {
    this.db = db;
    this.users = users;
    this.recoveryKeys = recoveryKeys;
  }

  private static final String USABLE =
      """
      SELECT count(*) FROM g_admin_user a JOIN g_user u USING(user_id)
      WHERE u.locked IS NOT TRUE AND EXISTS (
       SELECT 1 FROM user_entities e JOIN user_credentials c ON c.user_entity_user_id=e.id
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
  public boolean isUnlockedAdmin(UserId id) {
    return exists(
        db,
        "SELECT 1 FROM g_admin_user JOIN g_user USING(user_id) WHERE locked IS NOT TRUE AND user_id=?",
        id.value());
  }

  @Override
  public void setAdmin(UserId id, boolean admin) {
    users.lockSignInMethods(id);
    if (!admin) {
      db.update("DELETE FROM g_admin_user WHERE user_id=?", id.value());
    } else if (db.update(
            "INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING",
            id.value())
        == 1) recoveryKeys.delete(id);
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
