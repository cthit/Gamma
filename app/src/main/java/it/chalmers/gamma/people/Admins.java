package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Row;
import java.util.List;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class Admins {
  private static final String USABLE =
      """
      SELECT count(*) AS usable FROM g_admin_user a JOIN g_user u USING(user_id)
      WHERE NOT u.locked
        AND EXISTS (SELECT 1 FROM g_passkey_holder h WHERE h.name=cast(a.user_id AS varchar))
      """;

  private final Db db;
  private final People people;

  Admins(Db db, People people) {
    this.db = db;
    this.people = people;
  }

  public boolean isAdmin(UserId id) {
    return this.db.exists("SELECT 1 FROM g_admin_user WHERE user_id=?", id);
  }

  public List<UserId> all() {
    return this.db.list("SELECT user_id FROM g_admin_user", row -> new UserId(row.uuid("user_id")));
  }

  public void set(UserId id, boolean admin) {
    this.people.lockExisting(id);
    this.db.update(
        admin
            ? "INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING"
            : "DELETE FROM g_admin_user WHERE user_id=?",
        id);
  }

  public void lockAdminChanges() {
    this.db.lock(Lock.ADMINS);
  }

  public boolean lockIfActiveAdmin(UserId id) {
    return !this.db
        .list(
            """
            SELECT user_id FROM g_admin_user JOIN g_user u USING(user_id)
            WHERE NOT u.locked AND user_id=? FOR NO KEY UPDATE OF u
            """,
            row -> id,
            id)
        .isEmpty();
  }

  public long countUsable() {
    return this.db.get(USABLE, Admins::usable);
  }

  public long countUsableExcept(UserId id) {
    return this.db.get(USABLE + "AND a.user_id<>?", Admins::usable, id);
  }

  private static long usable(Row row) {
    return row.big("usable");
  }

  public boolean anyOrRecovering() {
    return this.db.exists("SELECT 1 FROM g_admin_user UNION ALL SELECT 1 FROM g_admin_recovery");
  }
}
