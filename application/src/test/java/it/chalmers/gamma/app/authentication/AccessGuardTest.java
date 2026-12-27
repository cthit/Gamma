package it.chalmers.gamma.app.authentication;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.apikey.domain.*;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.*;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccessGuardTest {
  private record Member(UserId userId, boolean isAdmin) implements Actor.SignedIn {}

  private record Setup(
      UUID userId, Instant startedAt, boolean isExpired, Actor.Setup.Reason setupReason)
      implements Actor.Setup {
    public long generation() {
      return 0;
    }
  }

  private record Api(ApiKeyId keyId, Set<ApiKeyScope> scopes, Optional<ClientUid> clientUid)
      implements Actor.Api {}

  private final UserId me = UserId.generate();
  private Actor actor;
  private final AccessGuard guard = new AccessGuard(() -> actor, null);

  @Test
  void eachCheckUsesTheCurrentSignInStep() {
    guard.require(isNotSignedIn());
    assertThrows(AccessDeniedException.class, guard::requireUser);
    actor = (Actor.SigningIn) () -> me;
    guard.require(isAtSignInStep());
    assertThrows(
        AccessDeniedException.class,
        () -> guard.requireEither(isSignedIn(), isMe(me), isNotSignedIn()));
    actor = new Member(me, false);
    assertSame(me, guard.requireUser().userId());
    guard.requireAll(isAtSignInStep(), isSignedIn(), isMe(me));
    assertThrows(
        AccessDeniedException.class, () -> guard.requireEither(isAdmin(), isMe(UserId.generate())));
    actor = new Member(me, true);
    guard.require(isAdmin());
  }

  @Test
  void setupRequiresAnUnexpiredSetupSessionAndNeverConfersUserAccess() {
    actor = new Setup(me.value(), Instant.now(), false, Actor.Setup.Reason.EMAIL);
    assertSame(actor, guard.requireSetup());
    assertThrows(AccessDeniedException.class, guard::requireUser);
    actor = new Setup(me.value(), Instant.EPOCH, true, Actor.Setup.Reason.EMAIL);
    assertThrows(AccessDeniedException.class, guard::requireSetup);
  }

  @Test
  void clientKeysRequireAnAssociatedClientAndTheUsersGrant() {
    var id = ApiKeyId.generate();
    var client = ClientUid.generate();
    var accepted =
        userHasAcceptedClient(
            me, (users, uid) -> users.contains(me) && uid.equals(client) ? Set.of(me) : Set.of());
    actor = new Api(id, Set.of(ApiKeyScope.ACCOUNTS_PROVISION), Optional.of(client));
    assertThrows(AccessDeniedException.class, () -> guard.require(accepted));
    actor = new Api(id, Set.of(ApiKeyScope.CLIENTS_SELF), Optional.empty());
    assertThrows(AccessDeniedException.class, guard::requireClient);
    assertThrows(AccessDeniedException.class, () -> guard.require(isClientApi()));
    assertThrows(AccessDeniedException.class, () -> guard.require(accepted));
    actor = new Api(id, Set.of(ApiKeyScope.CLIENTS_SELF), Optional.of(ClientUid.generate()));
    assertThrows(AccessDeniedException.class, () -> guard.require(accepted));
    actor = new Api(id, Set.of(ApiKeyScope.CLIENTS_SELF), Optional.of(client));
    assertEquals(client, guard.requireClient());
    guard.require(isClientApi());
    guard.require(accepted);
  }

  @Test
  void apiKeysGrantOnlyTheirOwnScopesAndDirectoryImpliesProfiles() {
    ApiKeyId key = ApiKeyId.generate();
    actor = new Api(key, Set.of(ApiKeyScope.DIRECTORY_READ), Optional.empty());
    assertSame(actor, guard.requireScope(ApiKeyScope.DIRECTORY_READ));
    assertSame(actor, guard.requireScope(ApiKeyScope.PROFILES_READ));
    guard.requireAll(isSpecificApi(key), hasScope(ApiKeyScope.PROFILES_READ));
    assertThrows(AccessDeniedException.class, () -> guard.requireScope(ApiKeyScope.GROUPS_READ));
    assertThrows(AccessDeniedException.class, guard::requireClient);
    assertThrows(
        AccessDeniedException.class,
        () ->
            guard.requireEither(isLocalRunner(), isSignedIn(), isSpecificApi(ApiKeyId.generate())));
  }
}
