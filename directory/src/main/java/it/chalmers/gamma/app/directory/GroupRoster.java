package it.chalmers.gamma.app.directory;

import java.util.List;

public record GroupRoster(GroupSummary group, List<RosterEntry> members) {
  public GroupRoster {
    members = List.copyOf(members);
  }
}
