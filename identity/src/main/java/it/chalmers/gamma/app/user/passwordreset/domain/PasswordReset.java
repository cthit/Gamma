package it.chalmers.gamma.app.user.passwordreset.domain;

import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

public record PasswordReset(UserId userId, Instant createdAt) {

  public static final Duration LIFETIME = Duration.ofMinutes(15);

  public static PasswordReset issue(UserId id, Instant now, Instant revokedAt) {
    Instant issuedAt = now.truncatedTo(ChronoUnit.MICROS);
    if (revokedAt != null && !issuedAt.isAfter(revokedAt)) issuedAt = revokedAt.plusMillis(1);
    return new PasswordReset(id, issuedAt);
  }

  public PasswordReset {
    Objects.requireNonNull(userId);
    Objects.requireNonNull(createdAt);
  }
}
