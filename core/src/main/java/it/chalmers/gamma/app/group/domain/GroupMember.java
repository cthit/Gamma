package it.chalmers.gamma.app.group.domain;

import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Objects;

public record GroupMember(Post post, UnofficialPostName unofficialPostName, GammaUser user) {

  public record Assignment(UserId userId, PostId postId) {}

  public Assignment assignment() {
    return new Assignment(user.id(), post.id());
  }

  public GroupMember {
    Objects.requireNonNull(post);
    Objects.requireNonNull(unofficialPostName);
    Objects.requireNonNull(user);
  }
}
