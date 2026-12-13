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
  private record Member(GammaUser gammaUser, boolean isAdmin) implements Actor.SignedIn {}

  private record Setup(
      UUID userId, Instant startedAt, boolean isExpired, Actor.Setup.Reason setupReason)
      implements Actor.Setup {
    public long generation() {
      return 0;
    }
  }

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
  private final UserId other = UserId.generate();
  private final ClientUid client = ClientUid.generate();
  private final ProfilePolicy policy =
      new ProfilePolicy(
          () -> actor,
          (users, id) -> users.contains(me.id()) && id.equals(client) ? Set.of(me.id()) : Set.of());

  @Test
  void userSessionsDistinguishTheOwnerFromOtherMembers() {
    assertEquals(HIDDEN, policy.access(me.id(), false));
    actor = (Actor.SigningIn) () -> me;
    assertEquals(EXTENDED, policy.access(me.id(), false));
    assertEquals(HIDDEN, policy.access(other, false));
    var member = new Member(me, false);
    actor = member;
    assertEquals(EXTENDED, policy.access(me.id(), false));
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
    actor = new Setup(me.id().value(), Instant.now(), false, Actor.Setup.Reason.EMAIL);
    assertEquals(EXTENDED, policy.access(me.id(), false));
    assertEquals(HIDDEN, policy.access(other, false));
    actor = new Setup(me.id().value(), Instant.EPOCH, true, Actor.Setup.Reason.EMAIL);
    assertEquals(HIDDEN, policy.access(me.id(), false));
    actor = new Actor.LocalRunner() {};
    assertEquals(EXTENDED, policy.access(other, false));
    assertEquals(HIDDEN, policy.access(other, true));
  }

  @Test
  void onlyAccountSyncKeysReadPrivateAndLockedAccounts() {
    actor = new Api(ApiKeyId.generate(), ApiKeyType.ALLOW_LIST, Optional.empty());
    assertEquals(HIDDEN, policy.access(me.id(), false));
    actor = new Api(ApiKeyId.generate(), ApiKeyType.INFO, Optional.empty());
    assertEquals(PUBLIC, policy.access(me.id(), false));
    assertEquals(HIDDEN, policy.access(me.id(), true));
    actor = new Api(ApiKeyId.generate(), ApiKeyType.CLIENT, Optional.empty());
    assertEquals(HIDDEN, policy.access(me.id(), false));
    actor = new Api(ApiKeyId.generate(), ApiKeyType.CLIENT, Optional.of(client));
    assertEquals(PUBLIC, policy.access(me.id(), false));
    assertEquals(HIDDEN, policy.access(me.id(), true));
    assertEquals(HIDDEN, policy.access(other, false));
    actor = new Api(ApiKeyId.generate(), ApiKeyType.ACCOUNT_SCAFFOLD, Optional.empty());
    assertEquals(EXTENDED, policy.access(other, true));
  }

  @Test
  void aClientBatchUsesOneSnapshotOfTheGrantsForJustTheRequestedPeople() {
    var count = new AtomicInteger();
    var requested = Set.of(me.id(), other);
    actor = new Api(ApiKeyId.generate(), ApiKeyType.CLIENT, Optional.of(client));
    var policy =
        new ProfilePolicy(
            () -> actor,
            (users, id) -> {
              assertEquals(requested, users);
              assertEquals(client, id);
              count.incrementAndGet();
              return Set.of(me.id());
            });
    var batch = policy.forUsers(requested);
    assertEquals(PUBLIC, batch.access(me.id(), false));
    assertEquals(HIDDEN, batch.access(me.id(), true));
    assertEquals(HIDDEN, batch.access(other, false));
    assertEquals(HIDDEN, batch.access(UserId.generate(), false));
    assertEquals(1, count.get());
  }

  @Test
  void oauthRequiresCurrentConsentAndTheEmailScopeForPrivateFields() {
    var profile = new ProfilePolicy.OAuthGrant(me.id(), client, Set.of("profile"));
    var email = new ProfilePolicy.OAuthGrant(me.id(), client, Set.of("email"));
    var unrelated = new ProfilePolicy.OAuthGrant(me.id(), ClientUid.generate(), Set.of("email"));
    var openid = new ProfilePolicy.OAuthGrant(me.id(), client, Set.of("openid"));
    assertEquals(PUBLIC, policy.access(profile, me.id(), false));
    assertEquals(EXTENDED, policy.access(email, me.id(), false));
    assertEquals(HIDDEN, policy.access(email, other, false));
    assertEquals(HIDDEN, policy.access(email, me.id(), true));
    assertEquals(HIDDEN, policy.access(unrelated, me.id(), false));
    assertEquals(HIDDEN, policy.access(openid, me.id(), false));
  }
}
