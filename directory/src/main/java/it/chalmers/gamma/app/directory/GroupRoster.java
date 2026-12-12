package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.group.domain.Group;
import java.util.List;

public record GroupRoster(GroupSummary group, List<RosterEntry> members) {
  public GroupRoster {
    members = List.copyOf(members);
  }

  public GroupRoster(Group group) {
    this(new GroupSummary(group), group.groupMembers().stream().map(RosterEntry::new).toList());
  }
}
