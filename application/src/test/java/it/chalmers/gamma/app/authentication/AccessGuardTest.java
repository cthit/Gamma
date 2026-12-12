package it.chalmers.gamma.app.authentication;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.apikey.domain.*;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.user.domain.*;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccessGuardTest {
  private record Member(GammaUser gammaUser, boolean isAdmin) implements Actor.SignedIn {}

  private record Setup(
      UUID userId, Instant startedAt, boolean isExpired, Actor.Setup.Reason setupReason)
      implements Actor.Setup {}

  private record Api(ApiKey key) implements Actor.Api {
    public ApiKey get() {
      return key;
    }

    public Optional<Client> getClient() {
      return Optional.empty();
    }
  }

  private final GammaUser me =
      new GammaUser(
          UserId.generate(),
          new Cid("jhalpert"),
          new Nick("Jim"),
          new FirstName("Jim"),
          new LastName("Halpert"),
          new AcceptanceYear(2020),
          Language.EN,
          null);
  private Actor actor;
  private final AccessGuard guard =
      new AccessGuard(
          new CurrentActor() {
            public Actor current() {
              return actor;
            }

            public boolean isRevoked(Instant revokedAt) {
              throw new AssertionError();
            }
          },
          null);

  @Test
  void eachCheckUsesTheCurrentSignInStep() {
    guard.require(isNotSignedIn());
    assertThrows(AccessDeniedException.class, guard::requireUser);
    actor = (Actor.SigningIn) () -> me;
    guard.require(isAtSignInStep());
    assertThrows(
        AccessDeniedException.class,
        () -> guard.requireEither(isSignedIn(), isMe(me.id()), isNotSignedIn()));
    actor = new Member(me, false);
    assertSame(me, guard.requireUser().gammaUser());
    guard.requireAll(isAtSignInStep(), isSignedIn(), isMe(me.id()));
    assertThrows(
        AccessDeniedException.class, () -> guard.requireEither(isAdmin(), isMe(UserId.generate())));
    actor = new Member(me, true);
    guard.require(isAdmin());
  }

  @Test
  void setupRequiresAnUnexpiredSetupSessionAndNeverConfersUserAccess() {
    actor = new Setup(me.id().value(), Instant.now(), false, Actor.Setup.Reason.EMAIL);
    assertSame(actor, guard.requireSetup());
    assertThrows(AccessDeniedException.class, guard::requireUser);
    actor = new Setup(me.id().value(), Instant.EPOCH, true, Actor.Setup.Reason.EMAIL);
    assertThrows(AccessDeniedException.class, guard::requireSetup);
  }

  @Test
  void apiKeysGrantOnlyTheirOwnScope() {
    ApiKey key =
        new ApiKey(
            ApiKeyId.generate(),
            new PrettyName("Read only"),
            new Text(),
            ApiKeyType.INFO,
            new ApiKeyToken("{bcrypt}test"));
    actor = new Api(key);
    assertSame(actor, guard.requireApi(ApiKeyType.INFO));
    guard.requireAll(isSpecificApi(key.id()), isApi(ApiKeyType.INFO));
    assertThrows(AccessDeniedException.class, guard::requireClient);
    assertThrows(
        AccessDeniedException.class,
        () ->
            guard.requireEither(isLocalRunner(), isSignedIn(), isSpecificApi(ApiKeyId.generate())));
  }
}
