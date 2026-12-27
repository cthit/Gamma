package it.chalmers.gamma.app.user;

import static it.chalmers.gamma.app.user.ProfileVisibility.Access.*;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.apikey.domain.*;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.*;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ProfilePolicyTest {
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
  private final UserId other = UserId.generate();
  private final ClientUid client = ClientUid.generate();
  private final ProfilePolicy policy =
      new ProfilePolicy(
          () -> actor,
          (users, id) -> users.contains(me) && id.equals(client) ? Set.of(me) : Set.of());

  @Test
  void userSessionsDistinguishTheOwnerFromOtherMembers() {
    assertEquals(HIDDEN, policy.access(me, false));
    actor = (Actor.SigningIn) () -> me;
    assertEquals(EXTENDED, policy.access(me, false));
    assertEquals(HIDDEN, policy.access(other, false));
    var member = new Member(me, false);
    actor = member;
    assertEquals(EXTENDED, policy.access(me, false));
    assertEquals(PUBLIC, policy.access(other, false));
    assertEquals(HIDDEN, policy.access(other, true));
    assertFalse(DirectoryVisibility.forUser(member).includesLockedAccounts());
    assertFalse(DirectoryVisibility.forUser(member).includesPostEmail());
    var admin = new Member(me, true);
    actor = admin;
    assertEquals(EXTENDED, policy.access(other, true));
    assertTrue(DirectoryVisibility.forUser(admin).includesLockedAccounts());
    assertTrue(DirectoryVisibility.forUser(admin).includesPostEmail());
  }

  @Test
  void setupIsLimitedToItsOwnerUntilExpiry() {
    actor = new Setup(me.value(), Instant.now(), false, Actor.Setup.Reason.EMAIL);
    assertEquals(EXTENDED, policy.access(me, false));
    assertEquals(HIDDEN, policy.access(other, false));
    actor = new Setup(me.value(), Instant.EPOCH, true, Actor.Setup.Reason.EMAIL);
    assertEquals(HIDDEN, policy.access(me, false));
    actor = new Actor.LocalRunner() {};
    assertEquals(EXTENDED, policy.access(other, false));
    assertEquals(HIDDEN, policy.access(other, true));
  }

  @Test
  void apiKeysNeverReceiveExtendedOrLockedAccessThroughProfilePolicy() {
    actor = new Api(ApiKeyId.generate(), Set.of(ApiKeyScope.ALLOWLIST_WRITE), Optional.empty());
    assertEquals(HIDDEN, policy.access(me, false));
    actor = new Api(ApiKeyId.generate(), Set.of(ApiKeyScope.ACCOUNTS_PROVISION), Optional.empty());
    assertEquals(HIDDEN, policy.access(other, true));
    assertEquals(HIDDEN, policy.access(me, false));
    actor =
        new Api(
            ApiKeyId.generate(),
            Set.of(ApiKeyScope.PROFILES_READ, ApiKeyScope.ACCOUNTS_PROVISION),
            Optional.empty());
    assertEquals(PUBLIC, policy.access(me, false));
    assertEquals(HIDDEN, policy.access(me, true));
    actor = new Api(ApiKeyId.generate(), Set.of(ApiKeyScope.DIRECTORY_READ), Optional.empty());
    assertEquals(PUBLIC, policy.access(me, false));
    assertEquals(HIDDEN, policy.access(me, true));
    actor = new Api(ApiKeyId.generate(), Set.of(ApiKeyScope.CLIENTS_SELF), Optional.empty());
    assertEquals(HIDDEN, policy.access(me, false));
    actor = new Api(ApiKeyId.generate(), Set.of(ApiKeyScope.CLIENTS_SELF), Optional.of(client));
    assertEquals(PUBLIC, policy.access(me, false));
    assertEquals(HIDDEN, policy.access(me, true));
    assertEquals(HIDDEN, policy.access(other, false));
  }

  @Test
  void aClientBatchUsesOneSnapshotOfTheGrantsForJustTheRequestedPeople() {
    var count = new AtomicInteger();
    var requested = Set.of(me, other);
    actor = new Api(ApiKeyId.generate(), Set.of(ApiKeyScope.CLIENTS_SELF), Optional.of(client));
    var policy =
        new ProfilePolicy(
            () -> actor,
            (users, id) -> {
              assertEquals(requested, users);
              assertEquals(client, id);
              count.incrementAndGet();
              return Set.of(me);
            });
    var batch = policy.forUsers(requested);
    assertEquals(PUBLIC, batch.access(me, false));
    assertEquals(HIDDEN, batch.access(me, true));
    assertEquals(HIDDEN, batch.access(other, false));
    assertEquals(HIDDEN, batch.access(UserId.generate(), false));
    assertEquals(1, count.get());
  }

  @Test
  void oauthRequiresCurrentConsentAndTheEmailScopeForPrivateFields() {
    var profile = new ProfilePolicy.OAuthGrant(me, client, Set.of("profile"));
    var email = new ProfilePolicy.OAuthGrant(me, client, Set.of("email"));
    var unrelated = new ProfilePolicy.OAuthGrant(me, ClientUid.generate(), Set.of("email"));
    var openid = new ProfilePolicy.OAuthGrant(me, client, Set.of("openid"));
    assertEquals(PUBLIC, policy.access(profile, me, false));
    assertEquals(EXTENDED, policy.access(email, me, false));
    assertEquals(HIDDEN, policy.access(email, other, false));
    assertEquals(HIDDEN, policy.access(email, me, true));
    assertEquals(HIDDEN, policy.access(unrelated, me, false));
    assertEquals(HIDDEN, policy.access(openid, me, false));
  }
}
