package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.user.SessionCleanupQueue;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcSessionCleanupQueue implements SessionCleanupQueue {
  private final JdbcTemplate db;

  public JdbcSessionCleanupQueue(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void enqueue(UserId user) {
    db.update(
        "INSERT INTO g_session_cleanup(user_id) VALUES (?) ON CONFLICT DO NOTHING", user.value());
  }

  @Override
  public Optional<Claim> claim() {
    return one(
        db,
        """
        WITH due AS (
          SELECT user_id FROM g_session_cleanup WHERE retry_after<=now()
          ORDER BY retry_after,user_id LIMIT 1 FOR UPDATE SKIP LOCKED
        )
        UPDATE g_session_cleanup c SET attempts=attempts+1,retry_after=now()+INTERVAL '2 minutes'
        FROM due WHERE c.user_id=due.user_id
        RETURNING c.user_id,c.attempts
        """,
        (r, n) -> new Claim(new UserId(uuid(r, "user_id")), r.getInt("attempts")));
  }

  @Override
  public void acknowledge(Claim claim) {
    db.update(
        "DELETE FROM g_session_cleanup WHERE user_id=? AND attempts=?",
        claim.user().value(),
        claim.attempt());
  }

  @Override
  public void retry(Claim claim) {
    int delay = Math.min(900, 5 << Math.min(8, claim.attempt() - 1));
    db.update(
        """
        UPDATE g_session_cleanup SET retry_after=now()+? * INTERVAL '1 second'
        WHERE user_id=? AND attempts=?
        """,
        delay,
        claim.user().value(),
        claim.attempt());
  }
}
