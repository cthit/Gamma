package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.UserId;
import java.util.Objects;

public record GroupMember(UserId userId, PostId postId, UnofficialPostName unofficialPostName) {

  public record Assignment(UserId userId, PostId postId) {}

  public Assignment assignment() {
    return new Assignment(userId, postId);
  }

  public GroupMember {
    Objects.requireNonNull(postId);
    Objects.requireNonNull(unofficialPostName);
    Objects.requireNonNull(userId);
  }
}
