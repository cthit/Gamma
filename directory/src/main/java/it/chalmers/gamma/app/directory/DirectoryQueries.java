package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.*;

public interface DirectoryQueries {
  List<PublicProfile> people(DirectoryVisibility visibility);

  Optional<PublicProfile> person(UUID id, DirectoryVisibility visibility);

  Optional<GroupRoster> group(UUID id, DirectoryVisibility visibility);

  List<GroupRoster> current(DirectoryVisibility visibility);

  List<GroupRoster> history(UUID user, DirectoryVisibility visibility);

  List<GroupRoster> holders(UUID post, DirectoryVisibility visibility);

  Map<UUID, GroupSummary> newestGroupsWhereHeld(UUID post);

  List<GroupRoster> yearbook(UUID superGroup, DirectoryVisibility visibility);

  List<SuperGroupSummary> related(UUID superGroup);

  List<SuperGroupSummary> superGroups();

  SearchIndex search(DirectoryVisibility visibility);

  record Assignment(UUID userId, UUID postId, String unofficialPostName) {}

  record SearchGroup(GroupSummary group, List<Assignment> members) {}

  record SearchIndex(
      List<PublicProfile> people,
      List<SuperGroupSummary> superGroups,
      List<SearchGroup> groups,
      List<PostSummary> posts) {}
}
