package it.chalmers.gamma.app.client;

import it.chalmers.gamma.app.client.ClientAuthorityFacade.*;
import it.chalmers.gamma.app.client.domain.authority.Authority;
import it.chalmers.gamma.app.directory.DirectoryReferences;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

record AuthorityDetails(
    Map<SuperGroupId, SuperGroupSummary> groups,
    Map<PostId, PostSummary> posts,
    Map<UserId, PublicProfile> people) {
  static AuthorityDetails load(
      List<Authority> authorities, DirectoryReferences directory, PublicProfiles profiles) {
    var groupIds = new HashSet<SuperGroupId>();
    var postIds = new HashSet<PostId>();
    var userIds = new HashSet<UserId>();
    for (var authority : authorities) {
      groupIds.addAll(authority.superGroups());
      userIds.addAll(authority.users());
      for (var pair : authority.superGroupPosts()) {
        groupIds.add(pair.superGroup());
        postIds.add(pair.post());
      }
    }
    return new AuthorityDetails(
        directory.superGroups(groupIds),
        directory.posts(postIds),
        profiles.publicProfiles(userIds));
  }

  void validate(Authority authority) throws MemberNotFoundException {
    if (!groups.keySet().containsAll(authority.superGroups()))
      throw new SuperGroupNotFoundException();
    for (var pair : authority.superGroupPosts()) {
      if (!groups.containsKey(pair.superGroup())) throw new SuperGroupNotFoundException();
      if (!posts.containsKey(pair.post())) throw new PostNotFoundException();
    }
    if (!people.keySet().containsAll(authority.users())) throw new UserNotFoundException();
  }

  List<UserId> visibleUsers(Authority authority) {
    return authority.users().stream().filter(people::containsKey).toList();
  }

  ClientAuthorityDTO describe(Authority authority) {
    return new ClientAuthorityDTO(
        authority.client().value(),
        authority.name().value(),
        authority.superGroups().stream()
            .map(groups::get)
            .sorted(
                Comparator.comparing(SuperGroupSummary::prettyName, String.CASE_INSENSITIVE_ORDER))
            .toList(),
        authority.superGroupPosts().stream()
            .map(pair ->
                new SuperGroupPostDTO(groups.get(pair.superGroup()), posts.get(pair.post())))
            .sorted(
                Comparator.comparing((SuperGroupPostDTO pair) -> pair.superGroup().prettyName())
                    .thenComparingInt(pair -> pair.post().order()))
            .toList(),
        visibleUsers(authority).stream()
            .map(people::get)
            .sorted(Comparator.comparing(PublicProfile::nick, String.CASE_INSENSITIVE_ORDER))
            .toList());
  }
}
