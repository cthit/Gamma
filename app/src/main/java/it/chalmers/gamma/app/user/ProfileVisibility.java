package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Set;

@FunctionalInterface
public interface ProfileVisibility {
  enum Access {
    HIDDEN,
    PUBLIC,
    EXTENDED
  }

  Access access(UserId user, boolean locked);

  default ProfileVisibility forUsers(Set<UserId> users) {
    return this;
  }

  default boolean visible(UserId user, boolean locked) {
    return access(user, locked) != Access.HIDDEN;
  }
}
