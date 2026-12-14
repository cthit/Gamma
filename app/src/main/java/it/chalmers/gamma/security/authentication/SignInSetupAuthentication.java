package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.user.domain.SessionStart;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SignInSetupAuthentication(
    UUID userId, Reason reason, Instant startedAt, long generation)
    implements GammaAuthentication, Actor.Setup, Serializable {

  public static final Duration VALIDITY = Duration.ofMinutes(15);

  public SignInSetupAuthentication(SessionStart start, Reason reason) {
    this(start.userId().value(), reason, start.startedAt(), start.generation());
  }

  public SignInSetupAuthentication {
    Objects.requireNonNull(userId);
    Objects.requireNonNull(reason);
    Objects.requireNonNull(startedAt);
  }

  public boolean isExpired() {
    return Instant.now().isAfter(this.startedAt.plus(VALIDITY));
  }

  @Override
  public Actor.Setup.Reason setupReason() {
    return switch (reason) {
      case NEW_ACCOUNT -> Actor.Setup.Reason.NEW_ACCOUNT;
      case ADMIN_RECOVERY -> Actor.Setup.Reason.ADMIN_RECOVERY;
      case EMAIL -> Actor.Setup.Reason.EMAIL;
      case RECOVERY_KEY -> Actor.Setup.Reason.RECOVERY_KEY;
    };
  }

  public enum Reason {
    NEW_ACCOUNT,
    ADMIN_RECOVERY,
    EMAIL,
    RECOVERY_KEY
  }
}
