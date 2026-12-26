package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Row;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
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

  Admins(Db db) {
    this.db = db;
  }

  public boolean isAdmin(UserId id) {
    return this.db.exists("SELECT 1 FROM g_admin_user WHERE user_id=?", id);
  }

  public List<UserId> all() {
    return this.db.list("SELECT user_id FROM g_admin_user", row -> new UserId(row.uuid("user_id")));
  }

  public void change(Set<UserId> promoted, Set<UserId> demoted) {
    var changed = new HashSet<>(promoted);
    changed.addAll(demoted);
    if (changed.isEmpty()) return;
    var locked =
        this.db.list(
            "SELECT 1 FROM g_user WHERE user_id = ANY (?) ORDER BY user_id FOR UPDATE",
            row -> 1,
            changed);
    if (locked.size() != changed.size()) throw Person.notFound();
    if (!promoted.isEmpty()) {
      this.db.update(
          """
          INSERT INTO g_admin_user(user_id,created_at)
          SELECT user_id,now() FROM unnest(?::uuid[]) AS added(user_id)
          ON CONFLICT DO NOTHING
          """,
          promoted);
    }
    if (!demoted.isEmpty()) {
      this.db.update("DELETE FROM g_admin_user WHERE user_id = ANY (?)", demoted);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void lockAdminChanges() {
    this.db.lock(Lock.ADMINS);
  }

  @Transactional(propagation = Propagation.MANDATORY)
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
