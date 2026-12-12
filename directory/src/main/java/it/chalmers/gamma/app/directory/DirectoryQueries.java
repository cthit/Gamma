package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.group.GroupFacade.GroupDTO;
import it.chalmers.gamma.app.group.GroupFacade.GroupWithMembersDTO;
import it.chalmers.gamma.app.post.PostFacade.PostDTO;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade.SuperGroupDTO;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.*;

public interface DirectoryQueries {
  List<PublicProfile> people(boolean admin);

  Optional<PublicProfile> person(UUID id, boolean admin);

  Optional<GroupWithMembersDTO> group(UUID id, boolean admin);

  List<GroupWithMembersDTO> current(boolean admin);

  List<GroupWithMembersDTO> history(UUID user, boolean admin);

  List<GroupWithMembersDTO> holders(UUID post, boolean admin);

  List<GroupWithMembersDTO> yearbook(UUID superGroup, boolean admin);

  List<SuperGroupDTO> superGroups();

  SearchIndex search(boolean admin);

  record Assignment(UUID userId, UUID postId, String unofficialPostName) {}

  record SearchGroup(GroupDTO group, List<Assignment> members) {}

  record SearchIndex(
      List<PublicProfile> people,
      List<SuperGroupDTO> superGroups,
      List<SearchGroup> groups,
      List<PostDTO> posts) {}
}
