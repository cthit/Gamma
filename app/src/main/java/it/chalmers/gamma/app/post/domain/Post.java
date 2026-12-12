package it.chalmers.gamma.app.post.domain;

import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.group.domain.EmailPrefix;
import java.util.Objects;

public record Post(PostId id, int version, Text name, EmailPrefix emailPrefix, Order order) {

  public Post {
    Objects.requireNonNull(id);
    Objects.requireNonNull(name);
    Objects.requireNonNull(emailPrefix);
  }

  public Post withOrder(Order newOrder) {
    return new Post(id, version, name, emailPrefix, newOrder);
  }
}
