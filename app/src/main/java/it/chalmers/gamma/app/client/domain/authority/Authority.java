package it.chalmers.gamma.app.client.domain.authority;

import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.List;
import java.util.Objects;

public record Authority(
    Client client,
    AuthorityName name,
    List<SuperGroup> superGroups,
    List<AuthoritySuperGroupPost> superGroupPosts,
    List<GammaUser> users) {

  public Authority {
    Objects.requireNonNull(client);
    Objects.requireNonNull(name);
    Objects.requireNonNull(superGroups);
    Objects.requireNonNull(superGroupPosts);
    Objects.requireNonNull(users);
  }
}
