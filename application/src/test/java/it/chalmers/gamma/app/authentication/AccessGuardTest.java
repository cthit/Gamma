package it.chalmers.gamma.app.authentication;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.apikey.domain.*;
import it.chalmers.gamma.app.client.domain.ClientUid;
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

  private record Api(ApiKeyId keyId, ApiKeyType keyType, Optional<ClientUid> clientUid)
      implements Actor.Api {}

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
  void clientKeysRequireAnAssociatedClientAndTheUsersGrant() {
    var id = ApiKeyId.generate();
    var client = ClientUid.generate();
    var accepted =
        userHasAcceptedClient(me.id(), (user, uid) -> user.equals(me.id()) && uid.equals(client));
    actor = new Api(id, ApiKeyType.ACCOUNT_SCAFFOLD, Optional.of(client));
    assertThrows(AccessDeniedException.class, () -> guard.require(accepted));
    actor = new Api(id, ApiKeyType.CLIENT, Optional.empty());
    assertThrows(AccessDeniedException.class, guard::requireClient);
    assertThrows(AccessDeniedException.class, () -> guard.require(isClientApi()));
    assertThrows(AccessDeniedException.class, () -> guard.require(accepted));
    actor = new Api(id, ApiKeyType.CLIENT, Optional.of(ClientUid.generate()));
    assertThrows(AccessDeniedException.class, () -> guard.require(accepted));
    actor = new Api(id, ApiKeyType.CLIENT, Optional.of(client));
    assertEquals(client, guard.requireClient());
    guard.require(isClientApi());
    guard.require(accepted);
  }

  @Test
  void apiKeysGrantOnlyTheirOwnScope() {
    ApiKeyId key = ApiKeyId.generate();
    actor = new Api(key, ApiKeyType.INFO, Optional.empty());
    assertSame(actor, guard.requireApi(ApiKeyType.INFO));
    guard.requireAll(isSpecificApi(key), isApi(ApiKeyType.INFO));
    assertThrows(AccessDeniedException.class, guard::requireClient);
    assertThrows(
        AccessDeniedException.class,
        () ->
            guard.requireEither(isLocalRunner(), isSignedIn(), isSpecificApi(ApiKeyId.generate())));
  }
}
