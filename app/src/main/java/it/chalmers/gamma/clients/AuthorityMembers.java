package it.chalmers.gamma.clients;

import static java.util.stream.Collectors.toSet;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.SuperGroupId;
import java.util.Set;
import java.util.stream.Stream;

public record AuthorityMembers(
    Set<SuperGroupId> superGroups, Set<PostIn> posts, Set<UserId> people) {

  public record PostIn(SuperGroupId superGroup, PostId post) {}

  Set<SuperGroupId> allSuperGroups() {
    return Stream.concat(this.superGroups.stream(), this.posts.stream().map(PostIn::superGroup))
        .collect(toSet());
  }

  Set<PostId> allPosts() {
    return this.posts.stream().map(PostIn::post).collect(toSet());
  }
}
