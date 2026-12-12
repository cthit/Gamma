package it.chalmers.gamma.app.client.domain.authority;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.UserId;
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
