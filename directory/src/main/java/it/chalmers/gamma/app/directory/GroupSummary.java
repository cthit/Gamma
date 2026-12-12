package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.image.domain.ImageUri;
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
  public GroupSummary(Group group) {
    this(
        group.id().value(),
        group.name().value(),
        group.displayName(),
        group.prettyName().value(),
        group.years().map(GroupYears::start).orElse(null),
        group.years().map(GroupYears::end).orElse(null),
        group.years().map(GroupYears::label).orElse(null),
        new SuperGroupSummary(group.superGroup()),
        group.version(),
        group.createdAt(),
        group.avatarUri().orElseGet(ImageUri::defaultGroupAvatar).version(),
        group.bannerUri().orElseGet(ImageUri::defaultGroupBanner).version());
  }

  public String yearsOrName() {
    return years != null ? years : baseName;
  }
}
