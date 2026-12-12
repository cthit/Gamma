package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.UserId;

public interface SessionRevocations {
  void revokeAll(UserId id);
}
