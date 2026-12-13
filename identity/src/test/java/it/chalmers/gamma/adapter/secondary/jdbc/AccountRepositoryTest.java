package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.allowlist.AllowListRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryReferences;
import it.chalmers.gamma.adapter.secondary.jdbc.user.AccountQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.user.JdbcAccountSecurity;
import it.chalmers.gamma.adapter.secondary.jdbc.user.JdbcProfileQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.user.UserAvatarRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.user.UserRepositoryAdapter;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyType;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.TestActor;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.ProfilePolicy;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.allowlist.AllowListFacade;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserAvatarRepository;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class AccountRepositoryTest extends DirectoryFixture {
  private UserRepository users;
  private CredentialRepository credentials;
  private final TestActor actors = new TestActor();

  @Override
  protected void configure() {
    super.configure();
    context.registerBean(BCryptPasswordEncoder.class, () -> new BCryptPasswordEncoder(4));
    context.registerBean(
        ProfilePolicy.class, () -> new ProfilePolicy(actors, (ids, client) -> Set.of()));
    context.register(
        AccountQueries.class,
        UserRepositoryAdapter.class,
        UserAvatarRepositoryAdapter.class,
        JdbcAccountSecurity.class);
  }

  @BeforeEach
  void start() {
    actors.signIn(seededAccount().id(), true);
    users = context.getBean(UserRepository.class);
    credentials = context.getBean(CredentialRepository.class);
  }

  @Test
  void anAllowListKeyCanCheckExistenceWithoutReadingProfiles() throws Exception {
    record Key(ApiKeyId keyId) implements Actor.Api {
      public ApiKeyType keyType() {
        return ApiKeyType.ALLOW_LIST;
      }

      public Optional<ClientUid> clientUid() {
        return Optional.empty();
      }
    }
    var key = new Key(ApiKeyId.generate());
    var guard = new AccessGuard(() -> key, null);
    var policy = new ProfilePolicy(() -> key, (users, app) -> Set.of());
    var profiles = new JdbcProfileQueries(db, policy);
    var list = new AllowListFacade(guard, new AllowListRepositoryAdapter(db), users);
    assertTrue(profiles.publicProfile(user).isEmpty());
    assertTrue(profiles.publicProfile(hidden).isEmpty());
    assertThrows(AllowListFacade.AlreadyAUserException.class, () -> list.allow("alice"));
    assertThrows(AllowListFacade.AlreadyAUserException.class, () -> list.allow("bruno"));
    list.allow("charlie");
    assertTrue(list.isAllowed("charlie"));
  }

  private Optional<GammaUser> account(UserId id) {
    return context
        .getBean(AccountQueries.class)
        .findById(id.value())
        .map(AccountQueries.Account::authenticatedProfile);
  }

  @Test
  void accountChangesRequireATransactionAndAreIndependentOfProfileVisibility() {
    actors.signIn(seededAccount().id(), false);
    assertThrows(IllegalTransactionStateException.class, () -> users.lockForChange(hidden));
    var tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    tx.executeWithoutResult(status -> {
      assertTrue(users.lockForChange(hidden).orElseThrow().extended().locked());
      assertTrue(users.lockForChange(UserId.generate()).isEmpty());
    });
  }

  @Test
  void anUnversionedProfileCanBeEditedExactlyOnceAtVersionZero() {
    db.update("UPDATE g_user SET version=NULL");
    var account = account(user).orElseThrow();
    users.save(account);
    assertThrows(StaleDomainObjectException.class, () -> users.save(account));
  }

  @Test
  void aTakenCidOrEmailIsReportedAsSuchAndLeavesTheAccountsUnchanged() {
    var sameCid =
        new GammaUser(
            UserId.generate(),
            new Cid("alice"),
            new Nick("other"),
            new FirstName("Test"),
            new LastName("Person"),
            new AcceptanceYear(2020),
            Language.EN,
            new UserExtended(new Email("other@example.org"), 0, false, null));
    var sameEmail =
        new GammaUser(
            UserId.generate(),
            new Cid("carol"),
            new Nick("carol"),
            new FirstName("Test"),
            new LastName("Person"),
            new AcceptanceYear(2020),
            Language.EN,
            new UserExtended(new Email("alice@example.org"), 0, false, null));

    assertThrows(UserRepository.CidAlreadyInUseException.class, () -> users.create(sameCid, null));
    assertThrows(
        UserRepository.EmailAlreadyInUseException.class, () -> users.create(sameEmail, null));
    assertThrows(
        UserRepository.EmailAlreadyInUseException.class,
        () ->
            users.setEmail(hidden, new Email("bruno@example.org"), new Email("alice@example.org")));

    assertEquals(2, db.queryForObject("SELECT count(*) FROM g_user", Integer.class));
    assertEquals(
        "bruno@example.org",
        db.queryForObject(
            "SELECT email FROM g_user WHERE user_id=?", String.class, hidden.value()));
  }

  @Test
  void aDeletedProfileCannotBeSaved() throws Exception {
    var current = account(user).orElseThrow();
    users.delete(user);
    assertThrows(StaleDomainObjectException.class, () -> users.save(current));
    assertTrue(account(user).isEmpty());
  }

  @Test
  void publicAndAdministrativeQueriesObserveDifferentVisibilityAndFieldSets() {
    var profiles = new JdbcProfileQueries(db, context.getBean(ProfileVisibility.class));
    var directory = new JdbcDirectoryQueries(db);
    actors.signIn(seededAccount().id(), false);
    assertEquals(
        directory.person(user.value(), DirectoryVisibility.PUBLIC), profiles.publicProfile(user));
    assertTrue(profiles.publicProfile(hidden).isEmpty());
    assertTrue(profiles.administrativeProfile(hidden).isEmpty());
    assertTrue(profiles.publicProfile(UserId.generate()).isEmpty());
    actors.signIn(seededAccount().id(), true);
    assertEquals(
        directory.person(hidden.value(), DirectoryVisibility.ADMINISTRATOR),
        profiles.publicProfile(hidden));
    var account = profiles.administrativeProfile(hidden).orElseThrow();
    assertEquals("bruno@example.org", account.email());
    assertTrue(account.locked());
    assertEquals("EN", account.language());
    assertTrue(profiles.administrativeProfile(UserId.generate()).isEmpty());
  }

  @Test
  void directoryAndRosterShareTheCurrentAvatarVersionWithoutPrivateProfileData() {
    credentials.setLocked(hidden, false);
    var avatar = new ImageUri("bruno.jpg");
    users.save(account(hidden).orElseThrow().withAvatarUri(avatar));
    actors.signIn(seededAccount().id(), false);
    var profiles = new JdbcProfileQueries(db, context.getBean(ProfileVisibility.class));
    var profile = profiles.publicProfile(hidden).orElseThrow();
    assertEquals(avatar.version(), profile.avatarVersion());
    var teammate =
        new JdbcDirectoryQueries(db)
            .group(group.id().value(), DirectoryVisibility.PUBLIC).orElseThrow().members().stream()
                .map(row -> row.user())
                .filter(member -> member.id().equals(hidden.value()))
                .findFirst()
                .orElseThrow();
    assertEquals(profile, teammate);

    actors.signIn(seededAccount().id(), true);
    users.save(account(hidden).orElseThrow().withAvatarUri(null));
    actors.signIn(seededAccount().id(), false);
    assertEquals(
        ImageUri.defaultUserAvatar().version(),
        profiles.publicProfile(hidden).orElseThrow().avatarVersion());
  }

  @Test
  void aProfileEditCannotOverwriteANewerAvatar() {
    var current = account(user).orElseThrow();
    var avatar = new ImageUri("alice.jpg");
    users.save(current.withAvatarUri(avatar));
    assertThrows(StaleDomainObjectException.class, () -> users.save(current));
    assertEquals(avatar, account(user).orElseThrow().extended().avatarUri());
  }

  @Test
  void adminAvatarRemovalCannotBeUndoneBySavingAStaleProfile() {
    var avatars = context.getBean(UserAvatarRepository.class);
    users.save(account(user).orElseThrow().withAvatarUri(new ImageUri("alice.jpg")));
    var stale = account(user).orElseThrow();
    avatars.removeAvatarUri(user);
    assertThrows(StaleDomainObjectException.class, () -> users.save(stale));
    assertTrue(avatars.getAvatarUri(user).isEmpty());
    assertThrows(java.util.NoSuchElementException.class, () -> avatars.removeAvatarUri(user));
  }

  @Test
  void clientReferenceLookupsReturnOnlyRequestedVisibleDirectoryEntries() {
    var entries = new JdbcDirectoryReferences(db);
    var profiles = new JdbcProfileQueries(db, context.getBean(ProfileVisibility.class));
    var parent = group.superGroupId();
    var groups = entries.superGroups(Set.of(parent, SuperGroupId.generate()));
    var posts = entries.posts(Set.of(post.id(), PostId.generate()));
    assertEquals(Set.of(parent), groups.keySet());
    assertEquals("digIT", groups.get(parent).prettyName());
    assertEquals(Set.of(post.id()), posts.keySet());
    assertEquals(post.emailPrefix().value(), posts.get(post.id()).emailPrefix());
    actors.signIn(seededAccount().id(), false);
    var ids = Set.of(user, hidden, UserId.generate());
    assertEquals(Set.of(user), withinQueries(1, () -> profiles.publicProfiles(ids)).keySet());
    actors.signIn(seededAccount().id(), true);
    assertEquals(
        Set.of(user, hidden), withinQueries(1, () -> profiles.publicProfiles(ids)).keySet());
  }
}
