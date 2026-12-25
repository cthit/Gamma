package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.SuperGroupId;
import java.util.List;
import java.util.Objects;

public record Authority(
    ClientUid client,
    AuthorityName name,
    List<SuperGroupId> superGroups,
    List<AuthoritySuperGroupPost> superGroupPosts,
    List<UserId> users) {

  public Authority {
    Objects.requireNonNull(client);
    Objects.requireNonNull(name);
    superGroups = List.copyOf(superGroups);
    superGroupPosts = List.copyOf(superGroupPosts);
    users = List.copyOf(users);
  }

  public Authority reassign(
      List<SuperGroupId> groups, List<AuthoritySuperGroupPost> posts, List<UserId> members) {
    return new Authority(client, name, groups, posts, members);
  }
}
