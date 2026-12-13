package it.chalmers.gamma.app.user.domain;

import java.time.Instant;

public record SessionState(long generation, Instant revokedAt) {
  public boolean acceptsLegacy(Instant issuedAt) {
    return generation == 0 && (revokedAt == null || issuedAt.isAfter(revokedAt));
  }

  public boolean accepts(long issuedGeneration, Instant issuedAt) {
    return issuedGeneration == 0 ? acceptsLegacy(issuedAt) : issuedGeneration == generation;
  }
}
