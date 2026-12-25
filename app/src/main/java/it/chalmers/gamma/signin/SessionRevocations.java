package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;

public interface SessionRevocations {
  void revokeAll(UserId id);
}
