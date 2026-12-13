package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import java.util.List;

public interface InfoQueries {
  sealed interface Scope {
    record Administrator() implements Scope {}

    record InfoKey(ApiKeyId id) implements Scope {}

    default DirectoryVisibility visibility() {
      return this instanceof Administrator
          ? DirectoryVisibility.ADMINISTRATOR
          : DirectoryVisibility.PUBLIC;
    }
  }

  List<GroupType> groups(Scope scope);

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
