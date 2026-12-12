package it.chalmers.gamma.app.authentication;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

public interface CurrentActor {
  @Nullable Actor current();

  boolean isRevoked(@Nullable Instant revokedAt);
}
