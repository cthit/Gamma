package it.chalmers.gamma.clients;

import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.SuperGroupId;
import java.util.Objects;

public record AuthoritySuperGroupPost(SuperGroupId superGroup, PostId post) {

  public AuthoritySuperGroupPost {
    Objects.requireNonNull(superGroup);
    Objects.requireNonNull(post);
  }
}
