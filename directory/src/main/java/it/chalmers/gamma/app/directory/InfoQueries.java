package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import java.util.List;

public interface InfoQueries {
  List<GroupType> forAdmin();

  List<GroupType> forInfoKey(ApiKeyId key);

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
