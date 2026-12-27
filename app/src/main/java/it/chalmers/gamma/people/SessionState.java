package it.chalmers.gamma.people;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record SessionState(long generation, @Nullable Instant revokedAt) {
  public boolean acceptsLegacy(Instant issuedAt) {
    return this.generation == 0 && (this.revokedAt == null || issuedAt.isAfter(this.revokedAt));
  }

  public boolean accepts(long issuedGeneration, Instant issuedAt) {
    return issuedGeneration == 0 ? acceptsLegacy(issuedAt) : issuedGeneration == this.generation;
  }
}
