package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.signin.SignInRequirements;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.signin.SignInSetup;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication.Reason;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SetupPasskeyAfterDoneTest {

  private final UUID userId = UUID.randomUUID();
  private final Instant revokedAt = Instant.now().minusSeconds(5);
  private boolean done;

  @Test
  void aSetupAddsNoPasskeyOnceItIsDone() {
    for (Reason reason : Reason.values()) {
      SignInSetupAuthenticationToken setup =
          new SignInSetupAuthenticationToken(
              new SignInSetupAuthentication(this.userId, reason, this.revokedAt.plusMillis(1), 0));

      this.done = false;
      assertTrue(managers().mayAddPasskeyNow(setup), reason.name());
      this.done = true;
      assertFalse(managers().mayAddPasskeyNow(setup), reason.name());
    }
  }

  private SignInAuthorizationManagers managers() {
    SignInRequirements requirements =
        id ->
            Optional.of(
                new UserSignInMethods(
                    new UserId(SetupPasskeyAfterDoneTest.this.userId),
                    false,
                    false,
                    done,
                    false,
                    true,
                    false,
                    new SessionState(0, SetupPasskeyAfterDoneTest.this.revokedAt)));
    return new SignInAuthorizationManagers(requirements, new SignInSetup(requirements, null));
  }
}
