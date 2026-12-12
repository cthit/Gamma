package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.UserId;

public interface ProfileVisibility {
  boolean haveAccessToUser(UserId id, boolean locked);

  boolean accessToExtended(UserId id);
}
