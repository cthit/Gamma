package it.chalmers.gamma.groups;

import java.util.UUID;

public record SuperGroupSummary(
    UUID id,
    int version,
    String name,
    String prettyName,
    String type,
    String svDescription,
    String enDescription) {
  public SuperGroupSummary(SuperGroup superGroup) {
    this(
        superGroup.id().value(),
        superGroup.version(),
        superGroup.name().value(),
        superGroup.prettyName().value(),
        superGroup.type().value(),
        superGroup.description().sv().value(),
        superGroup.description().en().value());
  }
}
