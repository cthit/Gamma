package it.chalmers.gamma.app.client.domain.authority;

import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import java.util.Objects;

public record AuthoritySuperGroupPost(SuperGroupId superGroup, PostId post) {

  public AuthoritySuperGroupPost {
    Objects.requireNonNull(superGroup);
    Objects.requireNonNull(post);
  }
}
