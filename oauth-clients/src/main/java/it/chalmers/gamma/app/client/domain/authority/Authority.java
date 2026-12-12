package it.chalmers.gamma.app.client.domain.authority;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.List;
import java.util.Objects;

public record Authority(
    ClientUid client,
    AuthorityName name,
    List<SuperGroup> superGroups,
    List<AuthoritySuperGroupPost> superGroupPosts,
    List<PublicProfile> users) {

  public Authority {
    Objects.requireNonNull(client);
    Objects.requireNonNull(name);
    superGroups = List.copyOf(superGroups);
    superGroupPosts = List.copyOf(superGroupPosts);
    users = List.copyOf(users);
  }

  public Authority reassign(
      List<SuperGroup> groups, List<AuthoritySuperGroupPost> posts, List<PublicProfile> members) {
    return new Authority(client, name, groups, posts, members);
  }
}
