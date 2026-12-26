package it.chalmers.gamma.access;

import java.time.Instant;

/**
 * When someone signed in or began to, and the generation of their sessions at that time. A session
 * of an older generation than the account has now is revoked.
 */
public record SessionStart(UserId userId, Instant startedAt, long generation) {
  public static SessionStart newAccount(UserId user) {
    return new SessionStart(user, Instant.now(), 0);
  }
}
