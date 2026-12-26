package it.chalmers.gamma.access;

import java.time.Instant;

public record SessionStart(UserId userId, Instant startedAt, long generation) {
  public static SessionStart newAccount(UserId user) {
    return new SessionStart(user, Instant.now(), 0);
  }
}
