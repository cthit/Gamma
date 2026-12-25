package it.chalmers.gamma.app.post.domain;

import it.chalmers.gamma.app.common.Text;
import java.util.Objects;

public record Post(PostId id, int version, Text name, EmailPrefix emailPrefix, Order order) {

  public Post {
    Objects.requireNonNull(id);
    Objects.requireNonNull(name);
    Objects.requireNonNull(emailPrefix);
  }
}
