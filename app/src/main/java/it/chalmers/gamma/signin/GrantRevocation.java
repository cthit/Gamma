package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;

/**
 * Ends what clients can do for someone, together with the person's own sessions.
 *
 * <p>The package oauth has the grants and does it. That package builds on this one, so this one can
 * only ask through an interface.
 */
public interface GrantRevocation {
  void revokeAll(UserId user);
}
