package it.chalmers.gamma.groups;

import it.chalmers.gamma.people.Name;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface GroupQueries {
  boolean exists(GroupId id);

  Optional<GroupId> named(Name name);

  List<GroupSummary> groups();

  List<Term> terms(SuperGroupId parent);

  record Term(String name, String prettyName, Optional<GroupYears> years, Instant createdAt) {
    int year() {
      return GroupYears.yearOf(years.map(GroupYears::start).orElse(null), createdAt);
    }
  }
}
