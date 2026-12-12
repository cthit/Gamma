package it.chalmers.gamma.app.user.passwordreset.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PasswordResetTest {
  private final UserId user = UserId.generate();
  private final Instant now = Instant.parse("2026-03-26T14:00:00.123456789Z");

  @Test
  void issueTimeUsesThePrecisionOfTheStoredTimestamp() {
    assertEquals(
        Instant.parse("2026-03-26T14:00:00.123456Z"),
        PasswordReset.issue(user, now, null).createdAt());
  }

  @Test
  void evenClockSkewCannotPutANewTokenBeforeTheLastRevocation() {
    var revoked = now.plusSeconds(5);
    assertEquals(revoked.plusMillis(1), PasswordReset.issue(user, now, revoked).createdAt());
  }
}
