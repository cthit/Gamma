package it.chalmers.gamma.app.authentication;

import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.UUID;

public final class TestActor implements CurrentActor {
  private record Member(GammaUser gammaUser, boolean isAdmin) implements Actor.SignedIn {}

  private record Setup(UUID userId, Reason setupReason, Instant startedAt, long generation)
      implements Actor.Setup {
    @Override
    public boolean isExpired() {
      return false;
    }
  }

  private Actor current;

  public void signIn(GammaUser user, boolean admin) {
    current = new Member(user, admin);
  }

  public void signOut() {
    current = null;
  }

  public void startSetup(
      UserId user, Actor.Setup.Reason reason, Instant startedAt, long generation) {
    current = new Setup(user.value(), reason, startedAt, generation);
  }

  @Override
  public Actor current() {
    return current;
  }
}
