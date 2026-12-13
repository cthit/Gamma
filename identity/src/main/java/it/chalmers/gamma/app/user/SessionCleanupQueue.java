package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;

public interface SessionCleanupQueue {
  record Claim(UserId user, int attempt) {}

  void enqueue(UserId user);

  Optional<Claim> claim();

  void acknowledge(Claim claim);

  void retry(Claim claim);
}
