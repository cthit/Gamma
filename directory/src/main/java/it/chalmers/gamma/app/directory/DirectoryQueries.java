package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.user.PublicProfile;
import java.util.*;

public interface DirectoryQueries {
  List<PublicProfile> people(boolean admin);

  Optional<PublicProfile> person(UUID id, boolean admin);

  Optional<GroupRoster> group(UUID id, boolean admin);

  List<GroupRoster> current(boolean admin);

  List<GroupRoster> history(UUID user, boolean admin);

  List<GroupRoster> holders(UUID post, boolean admin);

  List<GroupRoster> yearbook(UUID superGroup, boolean admin);

  List<SuperGroupSummary> related(UUID superGroup);

  List<SuperGroupSummary> superGroups();

  SearchIndex search(boolean admin);

  record Assignment(UUID userId, UUID postId, String unofficialPostName) {}

  record SearchGroup(GroupSummary group, List<Assignment> members) {}

  record SearchIndex(
      List<PublicProfile> people,
      List<SuperGroupSummary> superGroups,
      List<SearchGroup> groups,
      List<PostSummary> posts) {}
}
