package it.chalmers.gamma.app.client.domain.authority;

import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import java.util.Objects;

public record AuthoritySuperGroupPost(SuperGroup superGroup, Post post) {

  public AuthoritySuperGroupPost {
    Objects.requireNonNull(superGroup);
    Objects.requireNonNull(post);
  }
}
