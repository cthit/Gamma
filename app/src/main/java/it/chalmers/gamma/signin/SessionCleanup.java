package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.RetryBackoff;
import it.chalmers.gamma.platform.db.Db;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes the sessions of deleted accounts from Redis, since they hold personal data.
 *
 * <p>They have already stopped working. The deletion only queues the account, in its own
 * transaction, so that Redis can be down for a while without anything being forgotten.
 */
@Service
public class SessionCleanup {

  private static final Logger LOGGER = LoggerFactory.getLogger(SessionCleanup.class);
  private static final int BATCH_SIZE = 20;

  private record Job(UserId user, int attempt) {}

  private final Db db;
  private final FindByIndexNameSessionRepository<? extends Session> sessions;

  SessionCleanup(Db db, FindByIndexNameSessionRepository<? extends Session> sessions) {
    this.db = db;
    this.sessions = sessions;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void queueDeletedAccount(UserId user) {
    this.db.update(
        "INSERT INTO g_session_cleanup (user_id) VALUES (?) ON CONFLICT DO NOTHING", user);
  }

  /** Runs without a transaction, so that no lock is held while Redis works. */
  @Scheduled(fixedDelay = 1000, scheduler = "sessionCleanupScheduler")
  @Transactional(propagation = Propagation.NEVER)
  public void removeQueued() {
    for (int count = 0; count < BATCH_SIZE; count++) {
      var next = claimNext();
      if (next.isEmpty()) return;
      var job = next.get();
      try {
        eraseAttributesAndDeleteSessions(this.sessions, job.user());
      } catch (RuntimeException failure) {
        retryLater(job);
        LOGGER.warn(
            "Session cleanup will retry after attempt {} ({})",
            job.attempt(),
            failure.getClass().getSimpleName());
        continue;
      }
      done(job);
    }
  }

  /** Nobody else takes the job for two minutes. If Gamma stops meanwhile, it is taken again. */
  private Optional<Job> claimNext() {
    return this.db.find(
        """
        WITH due AS (
          SELECT user_id FROM g_session_cleanup WHERE retry_after <= now()
          ORDER BY retry_after, user_id LIMIT 1 FOR UPDATE SKIP LOCKED
        )
        UPDATE g_session_cleanup c
        SET attempts = attempts + 1, retry_after = now() + INTERVAL '2 minutes'
        FROM due WHERE c.user_id = due.user_id
        RETURNING c.user_id, c.attempts
        """,
        row -> new Job(new UserId(row.uuid("user_id")), row.number("attempts")));
  }

  /** The attributes first, since Redis keeps an ended session for some minutes. */
  private static <S extends Session> void eraseAttributesAndDeleteSessions(
      FindByIndexNameSessionRepository<S> sessions, UserId user) {
    sessions
        .findByPrincipalName(user.value().toString())
        .forEach((id, session) -> {
          Set.copyOf(session.getAttributeNames()).forEach(session::removeAttribute);
          sessions.save(session);
          sessions.deleteById(id);
        });
  }

  private void done(Job job) {
    this.db.update(
        "DELETE FROM g_session_cleanup WHERE user_id = ? AND attempts = ?",
        job.user(),
        job.attempt());
  }

  /** After 5 seconds, then twice as long each time, up to 15 minutes. */
  private void retryLater(Job job) {
    this.db.update(
        """
        UPDATE g_session_cleanup SET retry_after = now() + ? * INTERVAL '1 second'
        WHERE user_id = ? AND attempts = ?
        """,
        RetryBackoff.secondsAfterFailure(job.attempt()),
        job.user(),
        job.attempt());
  }
}
