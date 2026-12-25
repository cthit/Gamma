package it.chalmers.gamma.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.SignInSetupAuthentication.Reason;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.SessionState;
import it.chalmers.gamma.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.signin.methods.SignInSetup;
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
