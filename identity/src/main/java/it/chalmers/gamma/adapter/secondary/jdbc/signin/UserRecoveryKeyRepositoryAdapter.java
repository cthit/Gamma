package it.chalmers.gamma.adapter.secondary.jdbc.signin;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserRecoveryKeyRepositoryAdapter implements RecoveryKeyRepository {
  private final JdbcTemplate db;

  public UserRecoveryKeyRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public void save(UserId id, RecoveryKey key) {
    db.update(
        """
        INSERT INTO g_user_recovery_key(user_id,key_hash,created_at) VALUES(?,?,clock_timestamp())
        ON CONFLICT(user_id) DO UPDATE SET key_hash=excluded.key_hash,created_at=excluded.created_at
        """,
        id.value(),
        key.hashed());
  }

  @Override
  public Optional<Instant> createdAt(UserId id) {
    return one(
        db,
        "SELECT created_at FROM g_user_recovery_key WHERE user_id=?",
        (r, n) -> instant(r, "created_at"),
        id.value());
  }

  @Override
  public boolean matches(UserId id, RecoveryKey key) {
    return exists(
        db,
        "SELECT 1 FROM g_user_recovery_key WHERE user_id=? AND key_hash=?",
        id.value(),
        key.hashed());
  }

  @Override
  public void delete(UserId id) {
    db.update("DELETE FROM g_user_recovery_key WHERE user_id=?", id.value());
  }
}
