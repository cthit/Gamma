package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiDirectoryQueries {
  List<PublicProfile> users(Integer acceptanceYear);

  Optional<PublicProfile> user(UUID id);

  Optional<List<Membership>> userGroups(UUID userId, ApiKeyId key, Boolean active);

  Optional<List<Membership>> userGroupsUnfiltered(UUID userId, Boolean active);

  List<String> superGroupTypes(ApiKeyId key);

  List<SuperGroupView> superGroups(ApiKeyId key, String type);

  Optional<SuperGroupView> superGroup(ApiKeyId key, UUID id);

  List<GroupView> groups(ApiKeyId key, UUID superGroupId, String type, Boolean active);

  Optional<GroupView> group(ApiKeyId key, UUID id);

  Optional<List<RosterEntry>> groupMembers(ApiKeyId key, UUID groupId);

  Optional<List<SuperGroupMemberView>> superGroupMembers(
      ApiKeyId key, UUID superGroupId, Boolean active);

  List<SuperGroupTreeView> superGroupTree(ApiKeyId key, String type, Boolean active);

  List<PostSummary> posts();

  record Membership(
      GroupSummary group, boolean active, PostSummary post, String unofficialPostName) {}

  record SuperGroupView(SuperGroupSummary summary, UUID alumniOf) {}

  record GroupView(GroupSummary summary, boolean active) {}

  record SuperGroupMemberView(GroupSummary group, boolean active, RosterEntry member) {}

  record TreeGroupView(GroupSummary group, boolean active, List<RosterEntry> members) {
    public TreeGroupView {
      members = List.copyOf(members);
    }
  }

  record SuperGroupTreeView(
      SuperGroupView superGroup, boolean hasAvatar, boolean hasBanner, List<TreeGroupView> groups) {
    public SuperGroupTreeView {
      groups = List.copyOf(groups);
    }
  }
}
