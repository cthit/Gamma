package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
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
