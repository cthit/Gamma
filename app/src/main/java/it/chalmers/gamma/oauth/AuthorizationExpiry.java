package it.chalmers.gamma.oauth;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthorizationExpiry {
  private static final int BATCH_SIZE = 500;
  private static final int MAX_BATCHES = 20;

  @FunctionalInterface
  public interface Grants {
    int removeExpired(int limit);
  }

  private final Grants grants;

  public AuthorizationExpiry(Grants grants) {
    this.grants = grants;
  }

  @Scheduled(fixedDelay = 60000)
  @Transactional(propagation = Propagation.NEVER)
  public void expire() {
    for (int batch = 0; batch < MAX_BATCHES; batch++) {
      if (grants.removeExpired(BATCH_SIZE) < BATCH_SIZE) return;
    }
  }
}
