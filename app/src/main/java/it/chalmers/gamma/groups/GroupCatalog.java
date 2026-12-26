package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.platform.db.Db;
import java.time.Year;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** Which groups there are, without who is in them. {@link Yearbook} has the people. */
@Service
public class GroupCatalog {
  private static final ZoneId SWEDEN = ZoneId.of("Europe/Stockholm");

  private final Db db;

  GroupCatalog(Db db) {
    this.db = db;
  }

  /** Every group there is or was, newest first. Of the API keys, only that of a client may ask. */
  public List<GroupSummary> groups() {
    if (!(Caller.current() instanceof Caller.Member)) Caller.client();
    return this.db.list(
        GroupSummary.SELECT + " ORDER BY " + GroupSummary.NEWEST_FIRST, GroupSummary::read);
  }

  boolean exists(UUID id) {
    return this.db.exists("SELECT 1 FROM g_group WHERE group_id=?", id);
  }

  /** By another group than this one, which is null if it is not created yet. */
  boolean nameTaken(@Nullable UUID id, String name) {
    return this.db.exists(
        "SELECT 1 FROM g_group WHERE e_name=? AND group_id IS DISTINCT FROM ?::uuid", name, id);
  }

  /** What the group after the newest one would be called. Empty if there is none to go on from. */
  Optional<NewGroupSuggestion> suggestNext(UUID superGroup) {
    var groups =
        this.db.list(
            GroupSummary.SELECT + " WHERE g.super_group_id=? ORDER BY " + GroupSummary.NEWEST_FIRST,
            GroupSummary::read,
            superGroup);
    return groups.stream().findFirst().map(newest -> after(newest, groups));
  }

  private static NewGroupSuggestion after(GroupSummary newest, List<GroupSummary> groups) {
    var years = yearsOf(newest);
    if (years.isEmpty()) return new NewGroupSuggestion(null, newest.baseName(), null, null);
    var taken = groups.stream().flatMap(group -> yearsOf(group).stream()).toList();
    var next = GroupYears.suggestedYears(years.get(), taken, Year.now(SWEDEN).getValue());
    return new NewGroupSuggestion(
        GroupYears.nextName(newest.name(), years.get(), next),
        newest.baseName(),
        next.start(),
        next.end());
  }

  private static Optional<GroupYears> yearsOf(GroupSummary group) {
    return GroupYears.of(group.yearStart(), group.yearEnd());
  }

  /** The name is null if the old one does not end with its year. */
  record NewGroupSuggestion(
      @Nullable String name,
      String prettyName,
      @Nullable Integer yearStart,
      @Nullable Integer yearEnd) {}
}
