package it.chalmers.gamma.groups;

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
  public static String displayName(String baseName, Integer yearStart, Integer yearEnd) {
    return GroupYears.displayName(baseName, GroupYears.of(yearStart, yearEnd));
  }

  public String yearsOrName() {
    return years != null ? years : baseName;
  }
}
