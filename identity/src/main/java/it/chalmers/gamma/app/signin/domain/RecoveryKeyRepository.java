package it.chalmers.gamma.app.signin.domain;

import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.Optional;

public interface RecoveryKeyRepository {

  void save(UserId userId, RecoveryKey key);

  record Issued(Instant createdAt, long generation) {}

  Optional<Issued> issued(UserId userId);

  default Optional<Instant> createdAt(UserId userId) {
    return issued(userId).map(Issued::createdAt);
  }

  boolean matches(UserId userId, RecoveryKey key);

  void delete(UserId userId);
}
