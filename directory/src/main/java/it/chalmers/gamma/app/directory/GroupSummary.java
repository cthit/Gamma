package it.chalmers.gamma.app.directory;

import java.time.Instant;
import java.util.UUID;

/**
 * {@code prettyName} is the name people see, with the years ("digIT 25"). {@code baseName} is the
 * name without them ("digIT"), and {@code years} is just the years ("25", "24/25"), or null.
 */
public record GroupSummary(
    UUID id,
    String name,
    String prettyName,
    String baseName,
    Integer yearStart,
    Integer yearEnd,
    String years,
    SuperGroupSummary superGroup,
    int version,
    Instant createdAt,
    String avatarVersion,
    String bannerVersion) {
  public String yearsOrName() {
    return years != null ? years : baseName;
  }
}
