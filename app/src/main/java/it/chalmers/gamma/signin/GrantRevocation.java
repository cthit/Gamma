package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;

public interface GrantRevocation {
  void revokeAll(UserId user);
}
