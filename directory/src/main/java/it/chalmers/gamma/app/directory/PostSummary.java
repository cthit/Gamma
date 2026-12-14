package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.post.domain.Post;
import java.util.UUID;

public record PostSummary(
    UUID id, int version, String svName, String enName, String emailPrefix, int order) {
  public PostSummary(Post post) {
    this(
        post.id().value(),
        post.version(),
        post.name().sv().value(),
        post.name().en().value(),
        post.emailPrefix().value(),
        post.order().value());
  }
}
