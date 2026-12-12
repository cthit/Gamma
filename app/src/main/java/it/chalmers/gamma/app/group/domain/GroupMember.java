package it.chalmers.gamma.app.group.domain;

import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.Objects;

public record GroupMember(Post post, UnofficialPostName unofficialPostName, GammaUser user) {

  public GroupMember {
    Objects.requireNonNull(post);
    Objects.requireNonNull(unofficialPostName);
    Objects.requireNonNull(user);
  }
}
