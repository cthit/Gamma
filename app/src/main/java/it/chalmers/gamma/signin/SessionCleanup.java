package it.chalmers.gamma.signin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SessionCleanup {
  private static final Logger LOGGER = LoggerFactory.getLogger(SessionCleanup.class);
  private final SessionCleanupQueue queue;
  private final SessionRevocations sessions;

  public SessionCleanup(SessionCleanupQueue queue, SessionRevocations sessions) {
    this.queue = queue;
    this.sessions = sessions;
  }

  @Scheduled(fixedDelay = 1000, scheduler = "sessionCleanupScheduler")
  @Transactional(propagation = Propagation.NEVER)
  public void drain() {
    for (int count = 0; count < 20; count++) {
      var next = queue.claim();
      if (next.isEmpty()) return;
      var claim = next.get();
      try {
        sessions.revokeAll(claim.user());
      } catch (RuntimeException failure) {
        queue.retry(claim);
        LOGGER.warn(
            "Session cleanup will retry after attempt {} ({})",
            claim.attempt(),
            failure.getClass().getSimpleName());
        continue;
      }
      queue.acknowledge(claim);
    }
  }
}
