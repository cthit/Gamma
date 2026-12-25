package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.groups.RosterEntry;
import it.chalmers.gamma.groups.SuperGroupSummary;
import java.util.List;

public interface InfoQueries {
  List<GroupType> groups(ApiKeyId key);

  record GroupType(String type, List<Membership> superGroups) {
    public GroupType {
      superGroups = List.copyOf(superGroups);
    }
  }

  record Membership(
      SuperGroupSummary superGroup,
      boolean hasBanner,
      boolean hasAvatar,
      List<RosterEntry> members) {
    public Membership {
      members = List.copyOf(members);
    }
  }
}
