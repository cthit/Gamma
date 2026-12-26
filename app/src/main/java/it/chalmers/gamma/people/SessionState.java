package it.chalmers.gamma.people;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Which sessions of an account still count. Revoking them, which {@code signin.Credentials} does,
 * raises the generation.
 *
 * @param revokedAt the last time, or null
 */
public record SessionState(long generation, @Nullable Instant revokedAt) {
  /** For what was made before sessions had generations. Only the time tells then. */
  public boolean acceptsLegacy(Instant issuedAt) {
    return this.generation == 0 && (this.revokedAt == null || issuedAt.isAfter(this.revokedAt));
  }

  public boolean accepts(long issuedGeneration, Instant issuedAt) {
    return issuedGeneration == 0 ? acceptsLegacy(issuedAt) : issuedGeneration == this.generation;
  }
}
