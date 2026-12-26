package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.Db;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** The recovery key of each account, of which only a hash is kept. */
@Repository
public class RecoveryKeys {

  /** The generation is that of the account's sessions when the key was saved. */
  record Saved(Instant createdAt, long generation) {}

  private final Db db;

  RecoveryKeys(Db db) {
    this.db = db;
  }

  /** Replaces the one they had. */
  public void save(UserId user, RecoveryKey key) {
    this.db.update(
        """
        INSERT INTO g_user_recovery_key (user_id, key_hash, created_at, session_generation)
        SELECT user_id, ?, clock_timestamp(), session_generation
        FROM g_user WHERE user_id = ? FOR UPDATE
        ON CONFLICT (user_id) DO UPDATE
          SET key_hash = excluded.key_hash, created_at = excluded.created_at,
              session_generation = excluded.session_generation
        """,
        key.hashed(),
        user);
  }

  Optional<Saved> find(UserId user) {
    return this.db.find(
        "SELECT created_at, session_generation FROM g_user_recovery_key WHERE user_id = ?",
        row -> new Saved(row.time("created_at"), row.big("session_generation")),
        user);
  }

  public boolean exists(UserId user) {
    return find(user).isPresent();
  }

  boolean isRight(UserId user, RecoveryKey key) {
    return this.db.exists(
        "SELECT 1 FROM g_user_recovery_key WHERE user_id = ? AND key_hash = ?", user, key.hashed());
  }

  public void remove(UserId user) {
    this.db.update("DELETE FROM g_user_recovery_key WHERE user_id = ?", user);
  }
}
