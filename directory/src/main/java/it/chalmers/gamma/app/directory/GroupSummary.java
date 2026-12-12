package it.chalmers.gamma.app.directory;

import java.time.Instant;
import java.util.UUID;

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
