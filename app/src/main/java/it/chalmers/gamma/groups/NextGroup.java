package it.chalmers.gamma.groups;

import it.chalmers.gamma.platform.db.Db;
import java.time.Year;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

@Service
class NextGroup {
  private static final ZoneId SWEDEN = ZoneId.of("Europe/Stockholm");

  record Suggestion(@Nullable String name, String prettyName, Optional<GroupYears> years) {}

  private final Db db;

  NextGroup(Db db) {
    this.db = db;
  }

  Optional<Suggestion> after(SuperGroupId superGroup) {
    var groups =
        this.db.list(
            GroupSummary.SELECT + " WHERE g.super_group_id=? ORDER BY " + GroupSummary.NEWEST_FIRST,
            GroupSummary::read,
            superGroup);
    return groups.stream().findFirst().map(newest -> next(newest, groups));
  }

  private static Suggestion next(GroupSummary newest, List<GroupSummary> groups) {
    var years = newest.groupYears();
    if (years.isEmpty()) return new Suggestion(null, newest.baseName(), years);
    var taken = groups.stream().flatMap(group -> group.groupYears().stream()).toList();
    var next = GroupYears.suggestedYears(years.get(), taken, Year.now(SWEDEN).getValue());
    return new Suggestion(
        GroupYears.nextName(newest.name(), years.get(), next),
        newest.baseName(),
        Optional.of(next));
  }
}
