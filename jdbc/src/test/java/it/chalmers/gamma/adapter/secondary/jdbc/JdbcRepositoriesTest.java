package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.accountscaffold.JdbcAccountScaffold;
import it.chalmers.gamma.adapter.secondary.jdbc.apikey.ApiKeyRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.apikey.settings.ApiKeySettingsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.ClientRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.JdbcClientOwnership;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.ClientApprovalsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.JdbcApprovedClients;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.JdbcApprovedPeople;
import it.chalmers.gamma.adapter.secondary.jdbc.client.authority.ClientAuthorityRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.JdbcDeletionClients;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryReferences;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcGroupQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcInfoQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.group.*;
import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.adapter.secondary.jdbc.signin.UserRecoveryKeyRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.JdbcAlumniLinks;
import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.SuperGroupRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.user.*;
import it.chalmers.gamma.adapter.secondary.jdbc.user.admin.AdminRepositoryAdapter;
import it.chalmers.gamma.app.apikey.domain.*;
import it.chalmers.gamma.app.apikey.domain.settings.*;
import it.chalmers.gamma.app.client.domain.*;
import it.chalmers.gamma.app.client.domain.authority.*;
import it.chalmers.gamma.app.client.domain.restriction.*;
import it.chalmers.gamma.app.common.*;
import it.chalmers.gamma.app.consent.ApprovedClients;
import it.chalmers.gamma.app.datadeletion.DeletionClients;
import it.chalmers.gamma.app.group.domain.*;
import it.chalmers.gamma.app.group.domain.GroupRepository.UnofficialPostNameChange;
import it.chalmers.gamma.app.image.GroupImageQueries.Images;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.post.domain.*;
import it.chalmers.gamma.app.post.domain.Order;
import it.chalmers.gamma.app.supergroup.AlumniLinks;
import it.chalmers.gamma.app.supergroup.domain.*;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.SessionRevocations;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JdbcRepositoriesTest {
  @EnableTransactionManagement
  static class Transactions {}

  private final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");
  private final AnnotationConfigApplicationContext context =
      new AnnotationConfigApplicationContext();
  private JdbcTemplate db;
  private GroupRepository groups;
  private PostRepository posts;
  private UserRepository users;
  private SuperGroupRepository parents;
  private ApiKeyRepository keys;
  private ApiKeySettingsRepository settings;
  private PasswordResetRepository resets;
  private final SuperGroupType type = new SuperGroupType("committee");
  private final UserId user = UserId.generate();
  private final UserId hidden = UserId.generate();
  private boolean admin;
  private final List<Challenge> cancelled = new ArrayList<>();
  private Group group;
  private Post post;

  @BeforeAll
  void start() {
    postgres.start();
    var source =
        new DriverManagerDataSource(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    Flyway.configure().dataSource(source).load().migrate();
    db = new JdbcTemplate(source);
    context.registerBean(JdbcTemplate.class, () -> db);
    context.registerBean(JdbcTransactionManager.class, () -> new JdbcTransactionManager(source));
    context.registerBean(MasterSecret.class, () -> new MasterSecret(new byte[MasterSecret.BYTES]));
    context.register(NotificationOutbox.class);
    context.registerBean(BCryptPasswordEncoder.class, () -> new BCryptPasswordEncoder(4));
    context.registerBean(SessionRevocations.class, () -> id -> {});
    context.registerBean(
        MailService.class,
        () ->
            new MailService() {
              public void sendChallenge(
                  Challenge challenge, String to, String subject, String body) {}

              public void cancelChallenge(Challenge challenge) {
                cancelled.add(challenge);
              }

              public void sendSecurityNotification(String to, String subject, String body) {}

              public boolean sendSystemMail(String to, String subject, String body) {
                return true;
              }
            });
    context.registerBean(
        AuthorizationRevocations.class,
        () ->
            new AuthorizationRevocations() {
              public void revokeForUser(String name, String id) {}

              public void revokeForClient(String id) {}
            });
    context.registerBean(
        ProfileVisibility.class,
        () ->
            new ProfileVisibility() {
              public boolean haveAccessToUser(UserId id, boolean locked) {
                return admin || !locked;
              }

              public boolean accessToExtended(UserId id) {
                return admin || id.equals(user);
              }
            });
    context.register(
        Transactions.class,
        AccountQueries.class,
        UserRepositoryAdapter.class,
        ClientAuthorityRepositoryAdapter.class,
        ClientRepositoryAdapter.class,
        GroupRepositoryAdapter.class,
        PostRepositoryAdapter.class,
        SuperGroupRepositoryAdapter.class,
        ApiKeyRepositoryAdapter.class,
        ApiKeySettingsRepositoryAdapter.class,
        AdminRepositoryAdapter.class,
        UserRecoveryKeyRepositoryAdapter.class,
        UserPasswordResetRepositoryAdapter.class,
        UserActivationRepositoryAdapter.class,
        UserEmailChangeRepositoryAdapter.class,
        JdbcAlumniLinks.class);
    context.refresh();
    users = context.getBean(UserRepository.class);
    posts = context.getBean(PostRepository.class);
    groups = context.getBean(GroupRepository.class);
    parents = context.getBean(SuperGroupRepository.class);
    keys = context.getBean(ApiKeyRepository.class);
    settings = context.getBean(ApiKeySettingsRepository.class);
    resets = context.getBean(PasswordResetRepository.class);
  }

  @AfterAll
  void close() {
    context.close();
    postgres.stop();
  }

  @BeforeEach
  void seed() throws Exception {
    admin = true;
    db.execute(
        "TRUNCATE g_text, g_user, g_super_group_type,g_image_removal,g_notification_outbox CASCADE");
    db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES(?,now())",
        type.value());
    users.create(account(user, "alice", false), null);
    users.create(account(hidden, "bruno", true), null);
    parents.save(
        new SuperGroup(
            SuperGroupId.generate(),
            0,
            new Name("digit"),
            new PrettyName("digIT"),
            type,
            new Text()));
    post = addPost(1);
    var root =
        Group.create(
            new Name("digit-25"),
            new PrettyName("digIT"),
            Optional.empty(),
            parents.getAll().getFirst().id());
    groups.save(root.withGroupMembers(List.of(member(user, post), member(hidden, post))));
    group = groups.get(root.id()).orElseThrow();
  }

  private GammaUser account(UserId id, String cid, boolean locked) {
    return new GammaUser(
        id,
        new Cid(cid),
        new Nick(cid),
        new FirstName("Test"),
        new LastName("Person"),
        new AcceptanceYear(2020),
        Language.EN,
        new UserExtended(new Email(cid + "@example.org"), 0, locked, null));
  }

  private Post addPost(int order) {
    var id = PostId.generate();
    posts.save(new Post(id, 0, new Text("Post", "Position"), EmailPrefix.none(), new Order(order)));
    return posts.get(id).orElseThrow();
  }

  private GroupMember member(UserId id, Post position) {
    return new GroupMember(id, position.id(), UnofficialPostName.none());
  }

  private Group reload() {
    return groups.get(group.id()).orElseThrow();
  }

  private UnofficialPostNameChange rename(Post position, String from) {
    return new UnofficialPostNameChange(position.id(), from, new UnofficialPostName("Captain"));
  }

  @Test
  void publicProjectionsExcludeLockedPeopleButRetainTheirVisibleTeammates() {
    var queries = new JdbcDirectoryQueries(db);
    assertTrue(queries.person(hidden.value(), false).isEmpty());
    assertTrue(queries.history(hidden.value(), false).isEmpty());
    var alice = queries.person(user.value(), false).orElseThrow();
    assertEquals(List.of(alice), queries.people(false));
    var current = queries.current(false).getFirst();
    assertEquals(List.of(alice), current.members().stream().map(m -> m.user()).toList());
    assertEquals(current, queries.group(group.id().value(), false).orElseThrow());
    assertEquals(2, queries.group(group.id().value(), true).orElseThrow().members().size());
    assertTrue(queries.group(UUID.randomUUID(), true).isEmpty());
    assertEquals(List.of(current), queries.history(user.value(), false));
    assertEquals(List.of(current), queries.yearbook(group.superGroupId().value(), false));
    assertEquals(List.of(current), queries.holders(post.id().value(), false));
    assertEquals(2, queries.history(hidden.value(), true).getFirst().members().size());
    var publicIndex = queries.search(false);
    assertEquals(List.of(alice), publicIndex.people());
    assertEquals(1, publicIndex.groups().getFirst().members().size());
    assertEquals(user.value(), publicIndex.groups().getFirst().members().getFirst().userId());
    assertNull(publicIndex.posts().getFirst().emailPrefix());
    var adminIndex = queries.search(true);
    assertEquals(2, adminIndex.people().size());
    assertEquals(2, adminIndex.groups().getFirst().members().size());
    assertEquals(post.emailPrefix().value(), adminIndex.posts().getFirst().emailPrefix());
  }

  @Test
  void alumniLinksExtendTheYearbookWithoutExtendingMembershipOrVisibility() throws Exception {
    db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES('alumni',now())");
    var id = SuperGroupId.generate();
    var owner = group.superGroupId();
    var former = UserId.generate();
    users.create(account(former, "charlie", false), null);
    parents.save(
        new SuperGroup(
            id,
            0,
            new Name("didit"),
            new PrettyName("didIT"),
            new SuperGroupType("alumni"),
            new Text(),
            Optional.of(owner)));
    assertEquals(Optional.of(owner), parents.get(id).orElseThrow().alumniOf());
    var past =
        Group.create(
            new Name("digit-archived"),
            new PrettyName("digIT"),
            Optional.of(GroupYears.single(2001)),
            id);
    groups.save(past.withGroupMembers(List.of(member(former, post), member(hidden, post))));
    var queries = new JdbcDirectoryQueries(db);
    assertEquals(owner.value(), queries.related(id.value()).getFirst().id());
    assertEquals(id.value(), queries.related(owner.value()).getFirst().id());
    var publicHistory = queries.yearbook(owner.value(), false);
    assertEquals(2, publicHistory.size());
    assertTrue(publicHistory.stream().allMatch(term -> term.members().size() == 1));
    assertTrue(
        queries.yearbook(owner.value(), true).stream()
            .allMatch(term -> term.members().size() == 2));
    var archive = queries.yearbook(id.value(), false);
    assertEquals(1, archive.size());
    assertTrue(publicHistory.contains(archive.getFirst()));
    assertEquals(archive, queries.history(former.value(), false));
    assertEquals(Set.of(id), queries.superGroupsOf(former));
    assertEquals(Set.of(owner), queries.superGroupsOf(user));
    assertEquals(id.value(), queries.memberships(former).getFirst().group().superGroup().id());
    assertEquals(past.id().value(), archive.getFirst().group().id());
  }

  @Test
  void anApprovalWaitsForAnEditOfTheCurrentGroupAndIsRefusedOnceItsNameNoLongerMatches()
      throws Exception {
    db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES('alumni',now())");
    var alumni = SuperGroupId.generate();
    parents.save(
        new SuperGroup(
            alumni,
            0,
            new Name("didit"),
            new PrettyName("didIT"),
            new SuperGroupType("alumni"),
            new Text()));
    groups.save(
        Group.create(
            new Name("digit-01"),
            new PrettyName("digIT"),
            Optional.of(GroupYears.single(2001)),
            alumni));
    var links = context.getBean(AlumniLinks.Store.class);
    var entry =
        links.list().stream()
            .filter(listed -> listed.alumni().id().equals(alumni))
            .findFirst()
            .orElseThrow();
    var suggestion = assertInstanceOf(AlumniLinks.Suggestion.class, entry.status());
    var review =
        new AlumniLinks.Review(
            alumni,
            entry.alumni().version(),
            suggestion.current().id(),
            suggestion.current().version(),
            AlumniLinks.Decision.CONNECT);
    var current = parents.get(suggestion.current().id()).orElseThrow();
    var renamed = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var transaction = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var edit =
          pool.submit(() ->
              transaction.execute(status -> {
                parents.save(
                    new SuperGroup(
                        current.id(),
                        current.version(),
                        current.name(),
                        new PrettyName("New name"),
                        current.type(),
                        current.description(),
                        current.alumniOf()));
                renamed.countDown();
                try {
                  return release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                  throw new IllegalStateException(interrupted);
                }
              }));
      assertTrue(renamed.await(5, TimeUnit.SECONDS));
      var approval = pool.submit(() -> links.review(review));
      assertThrows(TimeoutException.class, () -> approval.get(500, TimeUnit.MILLISECONDS));
      release.countDown();
      assertEquals(true, edit.get(10, TimeUnit.SECONDS));
      var refused =
          assertThrows(ExecutionException.class, () -> approval.get(10, TimeUnit.SECONDS));
      assertInstanceOf(StaleDomainObjectException.class, refused.getCause());
    }
    assertTrue(parents.get(alumni).orElseThrow().alumniOf().isEmpty());
  }

  @Test
  void badAlumniTargetsCannotLeaveHalfCreatedGroupsOrDescriptions() {
    db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES('alumni',now())");
    var id = SuperGroupId.generate();
    var before = db.queryForObject("SELECT count(*) FROM g_text", Integer.class);
    var invalid =
        new SuperGroup(
            id,
            0,
            new Name("didit"),
            new PrettyName("didIT"),
            new SuperGroupType("alumni"),
            new Text(),
            Optional.of(SuperGroupId.generate()));
    assertThrows(SuperGroup.InvalidAlumniLinkException.class, () -> parents.save(invalid));
    assertTrue(parents.get(id).isEmpty());
    assertEquals(before, db.queryForObject("SELECT count(*) FROM g_text", Integer.class));
    assertThrows(
        SuperGroup.InvalidAlumniLinkException.class,
        () ->
            new SuperGroup(
                id, 0, invalid.name(), invalid.prettyName(), type, new Text(), invalid.alumniOf()));
    assertThrows(
        SuperGroup.InvalidAlumniLinkException.class,
        () ->
            new SuperGroup(
                id,
                0,
                invalid.name(),
                invalid.prettyName(),
                invalid.type(),
                new Text(),
                Optional.of(id)));
  }

  @Test
  void currentRostersUseTheTermBeforeCreationTimeAndKeepEmptyGroups() {
    var queries = new JdbcDirectoryQueries(db);
    var root =
        Group.create(
            new Name("digit-older"),
            new PrettyName("digIT"),
            Optional.of(GroupYears.single(2001)),
            group.superGroupId());
    groups.save(root);
    assertEquals(group.id().value(), queries.current(false).getFirst().group().id());
    db.update("UPDATE g_group SET year_start=2100 WHERE e_name='digit-older'");
    assertTrue(queries.current(false).getFirst().members().isEmpty());
    assertEquals(2, queries.yearbook(group.superGroupId().value(), false).size());
    assertEquals(1, queries.history(user.value(), false).size());
  }

  @Test
  void notificationAndAccountChangeCommitOrRollBackTogether() {
    var outbox = context.getBean(NotificationOutbox.class);
    var tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    var id = UUID.randomUUID();
    tx.executeWithoutResult(status -> {
      users.setLocked(user, true);
      outbox.enqueue(id, "confidential@example.org", Duration.ofMinutes(10));
      status.setRollbackOnly();
    });
    assertFalse(users.isLocked(user));
    assertTrue(outbox.next().isEmpty());
    assertTrue(outbox.enqueue(id, "confidential@example.org", Duration.ofMinutes(10)));
    var claim = outbox.next().orElseThrow();
    assertFalse(claim.ciphertext().contains("example.org"));
    assertEquals("confidential@example.org", outbox.payload(claim));
    assertThrows(
        IllegalStateException.class,
        () ->
            outbox.payload(new NotificationOutbox.Claim(UUID.randomUUID(), 1, claim.ciphertext())));
    outbox.acknowledge(claim);
    assertFalse(outbox.enqueue(id, "duplicate", Duration.ofMinutes(10)));
    assertTrue(outbox.claim(id).isEmpty());
    assertNull(
        db.queryForObject(
            "SELECT payload FROM g_notification_outbox WHERE delivery_id=?", String.class, id));
  }

  @Test
  void replacingAChallengeCancelsItsOldClaimOnlyWhenTheReplacementCommits() {
    var outbox = context.getBean(NotificationOutbox.class);
    var tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    var key = UUID.randomUUID();
    var original = UUID.randomUUID();
    var replacement = UUID.randomUUID();
    var lifetime = Duration.ofMinutes(10);
    outbox.replace(key, original, "first", lifetime);
    var old = outbox.claim(original).orElseThrow();
    tx.executeWithoutResult(status -> {
      outbox.replace(key, replacement, "second", lifetime);
      assertFalse(outbox.isCurrent(old));
      status.setRollbackOnly();
    });
    assertTrue(outbox.isCurrent(old));
    assertTrue(outbox.claim(replacement).isEmpty());
    outbox.replace(key, replacement, "second", lifetime);
    assertFalse(outbox.isCurrent(old));
    outbox.retry(old);
    outbox.acknowledge(old);
    var current = outbox.next().orElseThrow();
    assertEquals(replacement, current.id());
    assertEquals(1, current.attempt());
    assertEquals("second", outbox.payload(current));
    assertTrue(outbox.isCurrent(current));
    outbox.acknowledge(current);
    assertFalse(outbox.isCurrent(current));
    assertTrue(outbox.next().isEmpty());
  }

  @Test
  void aCancelledChallengeIsNeitherDeliveredNorRetriedAndCanBeIssuedAgain() {
    var outbox = context.getBean(NotificationOutbox.class);
    var key = UUID.randomUUID();
    var other = UUID.randomUUID();
    var revoked = UUID.randomUUID();
    var lifetime = Duration.ofMinutes(10);
    outbox.replace(key, revoked, "revoked", lifetime);
    outbox.replace(other, UUID.randomUUID(), "unrelated", lifetime);
    var claimed = outbox.claim(revoked).orElseThrow();

    outbox.cancel(key);

    assertFalse(outbox.isCurrent(claimed));
    outbox.retry(claimed);
    assertEquals("unrelated", outbox.payload(outbox.next().orElseThrow()));
    assertTrue(outbox.next().isEmpty());
    var reissued = UUID.randomUUID();
    outbox.replace(key, reissued, "current", lifetime);
    assertEquals("current", outbox.payload(outbox.claim(reissued).orElseThrow()));
  }

  @Test
  void onlyOneWorkerCanClaimAndAStaleWorkerCannotAcknowledgeARetry() throws Exception {
    var outbox = context.getBean(NotificationOutbox.class);
    var id = UUID.randomUUID();
    outbox.enqueue(id, "retry", Duration.ofMinutes(5));
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var start = new CountDownLatch(1);
      Callable<Optional<NotificationOutbox.Claim>> take =
          () -> {
            start.await();
            return outbox.next();
          };
      var a = pool.submit(take);
      var b = pool.submit(take);
      start.countDown();
      var attempts = List.of(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
      assertEquals(1, attempts.stream().filter(Optional::isPresent).count());
      var first = attempts.stream().flatMap(Optional::stream).findFirst().orElseThrow();
      outbox.retry(first);
      assertTrue(outbox.next().isEmpty());
      db.update("UPDATE g_notification_outbox SET retry_after=now()");
      var second = outbox.claim(id).orElseThrow();
      assertEquals(2, second.attempt());
      outbox.acknowledge(first);
      db.update("UPDATE g_notification_outbox SET retry_after=now()");
      assertEquals(3, outbox.next().orElseThrow().attempt());
      db.update("UPDATE g_notification_outbox SET retry_after=now(),expires_at=now()");
      assertTrue(outbox.next().isEmpty());
      assertEquals(1, outbox.expire());
    }
  }

  @Test
  void groupImageQueriesDistinguishMissingGroupsDefaultsAndUploads() throws Exception {
    var images = new JdbcGroupImages(db);
    var parent = group.superGroupId();
    assertTrue(images.imagesOf(GroupId.generate()).isEmpty());
    assertEquals(
        new Images(Optional.empty(), Optional.empty()), images.imagesOf(group.id()).orElseThrow());
    assertTrue(images.uploadsOf(parent).isEmpty());

    var avatar = Optional.of(new ImageUri("portrait.png"));
    var banner = Optional.of(new ImageUri("cover.jpg"));
    groups.setAvatarUri(group.id(), avatar, g -> {});
    groups.setBannerUri(group.id(), banner, g -> {});
    assertEquals(new Images(avatar, banner), images.imagesOf(group.id()).orElseThrow());
    assertEquals(List.of(new Images(avatar, banner)), images.uploadsOf(parent));
    groups.setAvatarUri(group.id(), Optional.empty(), g -> {});
    assertEquals(List.of(new Images(Optional.empty(), banner)), images.uploadsOf(parent));
    groups.setBannerUri(group.id(), Optional.empty(), g -> {});
    assertTrue(images.uploadsOf(parent).isEmpty());
  }

  @Test
  void groupImagesAreQueuedOnlyOnCommitIncludingCascadeDeletes() throws Exception {
    groups.setAvatarUri(group.id(), Optional.of(new ImageUri("old.jpg")), g -> {});
    groups.setBannerUri(group.id(), Optional.of(new ImageUri("cover.jpg")), g -> {});
    new TransactionTemplate(context.getBean(JdbcTransactionManager.class))
        .executeWithoutResult(status -> {
          assertDoesNotThrow(() -> groups.setAvatarUri(group.id(), Optional.empty(), g -> {}));
          status.setRollbackOnly();
        });
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_image_removal", Integer.class));
    groups.setAvatarUri(group.id(), Optional.of(new ImageUri("new.jpg")), g -> {});
    assertEquals(
        List.of("old.jpg"), db.queryForList("SELECT image_uri FROM g_image_removal", String.class));
    groups.delete(group.id());
    assertEquals(
        List.of("cover.jpg", "new.jpg", "old.jpg"),
        db.queryForList("SELECT image_uri FROM g_image_removal ORDER BY image_uri", String.class));
  }

  @Test
  void groupCatalogProjectsHeadersAndTermsWithoutRepeatingAssignments() {
    var catalog = new JdbcGroupQueries(db);
    assertTrue(catalog.exists(group.id()));
    assertFalse(catalog.exists(GroupId.generate()));
    assertEquals(group.id(), catalog.named(group.name()).orElseThrow());
    assertTrue(catalog.named(new Name("missing")).isEmpty());
    assertEquals(
        List.of(
            new JdbcDirectoryQueries(db).group(group.id().value(), false).orElseThrow().group()),
        catalog.groups());
    var terms = catalog.terms(group.superGroupId());
    assertEquals(1, terms.size());
    assertEquals(group.prettyName().value(), terms.getFirst().prettyName());
    assertEquals(group.years(), terms.getFirst().years());
    assertTrue(catalog.terms(SuperGroupId.generate()).isEmpty());
  }

  @Test
  void aCombinedEditAdvancesTheTwoPublishedRevisionsInOneSave() {
    var fresh =
        Group.create(
            new Name("digit26"),
            new PrettyName("digIT"),
            Optional.of(GroupYears.single(2026)),
            group.superGroupId());
    groups.save(
        fresh.withGroupMembers(List.of(member(user, post))),
        GroupRepository.Revision.DETAILS_AND_ROSTER);
    var created = groups.get(fresh.id()).orElseThrow();
    assertEquals(2, created.version());
    assertTrue(created.hasMember(user));
    var revised =
        created.revise(
            created.version(),
            new Name("digit27"),
            created.prettyName(),
            Optional.of(GroupYears.single(2027)),
            created.superGroupId());
    groups.save(
        revised.withGroupMembers(List.of(member(hidden, post))),
        GroupRepository.Revision.DETAILS_AND_ROSTER);
    var updated = groups.get(fresh.id()).orElseThrow();
    assertEquals(4, updated.version());
    assertEquals("digIT 27", updated.displayName());
    assertTrue(updated.hasMember(hidden));
    assertFalse(updated.hasMember(user));
    assertThrows(
        StaleDomainObjectException.class,
        () -> groups.save(created, GroupRepository.Revision.DETAILS_AND_ROSTER));
  }

  @Test
  void aFailedCombinedEditLeavesNoNewGroupOrPartialRoster() {
    var invalid =
        Group.create(
                new Name("digit26"),
                new PrettyName("digIT"),
                Optional.empty(),
                group.superGroupId())
            .withGroupMembers(List.of(member(user, post), member(UserId.generate(), post)));
    assertThrows(
        GroupRepository.UserNotFoundRuntimeException.class,
        () -> groups.save(invalid, GroupRepository.Revision.DETAILS_AND_ROSTER));
    assertTrue(groups.get(invalid.id()).isEmpty());
  }

  @Test
  void newGroupStartsAtFirstVersion() {
    assertEquals(1, group.version());
    assertEquals(2, group.groupMembers().size());
  }

  @Test
  void theWriteModelHasEveryAssignmentEvenWhenThePublicReadHidesALockedAccount() {
    admin = false;
    assertTrue(reload().hasMember(hidden));
    assertFalse(groups.isEmpty());
    var roster = new JdbcDirectoryQueries(db).group(group.id().value(), false).orElseThrow();
    assertEquals(
        List.of(user.value()), roster.members().stream().map(row -> row.user().id()).toList());
  }

  @Test
  void unknownMemberAndParentLeaveThePriorGroupIntact() {
    var missingUser = group.withGroupMembers(List.of(member(UserId.generate(), post)));
    assertThrows(
        GroupRepository.UserNotFoundRuntimeException.class, () -> groups.save(missingUser));
    var missingParent =
        group.revise(
            group.version(),
            group.name(),
            group.prettyName(),
            group.years(),
            SuperGroupId.generate());
    assertThrows(
        GroupRepository.SuperGroupNotFoundRuntimeException.class, () -> groups.save(missingParent));
    assertEquals(group.version(), reload().version());
    assertEquals(2, reload().groupMembers().size());
  }

  @Test
  void byMemberReturnsTheEntireVisibleRoster() {
    var directory = new JdbcDirectoryQueries(db);
    assertEquals(2, directory.history(user.value(), true).getFirst().members().size());
    assertEquals(1, directory.history(user.value(), false).getFirst().members().size());
  }

  @Test
  void byPostReturnsOneGroupEvenWithTwoHolders() {
    var holders = new JdbcDirectoryQueries(db).holders(post.id().value(), true);
    assertEquals(1, holders.size());
    assertEquals(2, holders.getFirst().members().size());
  }

  @Test
  void aLegacyGroupWithoutAVersionCannotBeOverwrittenByAnEarlierEdit() throws Exception {
    db.update("UPDATE g_group SET version=NULL");
    var before = reload();
    groups.setAvatarUri(group.id(), Optional.of(new ImageUri("new.png")), g -> {});
    assertThrows(StaleDomainObjectException.class, () -> groups.save(before));
    assertEquals(1, reload().version());

    db.update("UPDATE g_group SET version=NULL");
    var unversioned = reload();
    groups.save(unversioned, GroupRepository.Revision.DETAILS_AND_ROSTER);
    assertEquals(2, reload().version());
  }

  @Test
  void theFirstEditOfAnUnversionedParentOrPostAdvancesItsVersion() {
    db.update("UPDATE g_super_group SET version=NULL");
    db.update("UPDATE g_post SET version=NULL");
    var parent = parents.get(group.superGroupId()).orElseThrow();
    var position = posts.get(post.id()).orElseThrow();
    parents.save(parent);
    posts.save(position);
    assertThrows(StaleDomainObjectException.class, () -> parents.save(parent));
    assertThrows(StaleDomainObjectException.class, () -> posts.save(position));
  }

  @Test
  void anUnversionedProfileAndKeyCanBeEditedExactlyOnceAtVersionZero() {
    var key = createKey(ApiKeyType.INFO);
    settings.createEmptyInfoSettings(key);
    db.update("UPDATE g_api_key_settings SET version=NULL");
    db.update("UPDATE g_user SET version=NULL");
    var account = users.get(user).orElseThrow();
    var info = settings.getInfoSettings(key);
    users.save(account);
    settings.setInfoSettings(key, info);
    assertThrows(StaleDomainObjectException.class, () -> users.save(account));
    assertThrows(StaleDomainObjectException.class, () -> settings.setInfoSettings(key, info));
  }

  @Test
  void aStaleGroupCannotOverwriteAnotherEdit() {
    groups.save(group.withGroupMembers(List.of()));
    assertThrows(StaleDomainObjectException.class, () -> groups.save(group));
    assertTrue(reload().groupMembers().isEmpty());
  }

  @Test
  void aDeletedGroupCannotBeRecreatedByAnEdit() throws Exception {
    groups.delete(group.id());
    assertThrows(StaleDomainObjectException.class, () -> groups.save(group));
  }

  @Test
  void concurrentSavesAcceptOnlyOneWriter() throws Exception {
    var start = new CyclicBarrier(2);
    Callable<Boolean> save =
        () -> {
          start.await(5, TimeUnit.SECONDS);
          try {
            groups.save(group);
            return true;
          } catch (StaleDomainObjectException stale) {
            return false;
          }
        };
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var first = pool.submit(save);
      var second = pool.submit(save);
      assertNotEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
    }
    assertEquals(group.version() + 1, reload().version());
  }

  @Test
  void rosterWritesAndRemovalsContinuePastTheFirstBatch() {
    var assignments = new ArrayList<GroupMember>();
    for (int n = 0; n < 257; n++) {
      var position = addPost(n + 2);
      var title = n % 2 == 0 ? UnofficialPostName.none() : new UnofficialPostName("Team " + n);
      assignments.add(new GroupMember(user, position.id(), title));
    }
    groups.save(group.withGroupMembers(assignments));
    var expanded = reload();
    assertEquals(Set.copyOf(assignments), Set.copyOf(expanded.groupMembers()));
    groups.save(expanded.withGroupMembers(List.of()));
    assertTrue(reload().groupMembers().isEmpty());
  }

  @Test
  void replacingMembersOnlyChangesRequestedAssignments() {
    var other = addPost(0);
    groups.save(group.withGroupMembers(List.of(member(user, post), member(user, other))));
    assertEquals(
        Set.of(other.id(), post.id()),
        Set.copyOf(reload().groupMembers().stream().map(GroupMember::postId).toList()));
    var directory = new JdbcDirectoryQueries(db);
    var memberships = directory.memberships(user);
    assertEquals(2, memberships.size());
    assertEquals(
        Set.of(other.id().value(), post.id().value()),
        Set.copyOf(memberships.stream().map(m -> m.post().id()).toList()));
    assertEquals(Set.of(group.superGroupId()), directory.superGroupsOf(user));
    assertTrue(directory.memberships(hidden).isEmpty());
    assertTrue(directory.superGroupsOf(hidden).isEmpty());
  }

  @Test
  void missingPostRollsBackGroupAndRosterChanges() throws Exception {
    var removed = addPost(2);
    posts.delete(removed.id());
    var edited = group.withGroupMembers(List.of(member(user, removed)));
    assertThrows(GroupRepository.PostNotFoundRuntimeException.class, () -> groups.save(edited));
    assertEquals(2, reload().groupMembers().size());
    assertEquals(group.version(), reload().version());
  }

  @Test
  void renamingOnAPartialRosterKeepsLockedMembers() throws Exception {
    admin = false;
    assertEquals(
        group.version() + 1,
        groups
            .changeUnofficialPostNames(group.id(), user, List.of(rename(post, "")))
            .orElseThrow());
    assertEquals(
        "Captain",
        reload().groupMembers().stream()
            .filter(m -> m.userId().equals(user))
            .findFirst()
            .orElseThrow()
            .unofficialPostName()
            .value());
    admin = true;
    assertEquals(2, reload().groupMembers().size());
    assertEquals(
        UnofficialPostName.none().value(),
        new JdbcDirectoryQueries(db).memberships(hidden).getFirst().unofficialPostName());
  }

  @Test
  void emptyRenameDoesNotAdvanceTheVersion() throws Exception {
    assertTrue(groups.changeUnofficialPostNames(group.id(), user, List.of()).isEmpty());
    assertEquals(group.version(), reload().version());
  }

  @Test
  void conflictingNameRollsBackTheWholeBatch() {
    var second = addPost(2);
    groups.save(group.withGroupMembers(List.of(member(user, post), member(user, second))));
    var before = reload();
    var ordered = new ArrayList<>(List.of(post, second));
    ordered.sort(Comparator.comparing(p -> p.id().value()));
    assertThrows(
        StaleDomainObjectException.class,
        () ->
            groups.changeUnofficialPostNames(
                group.id(),
                user,
                List.of(rename(ordered.getLast(), "Changed"), rename(ordered.getFirst(), ""))));
    assertEquals(before, reload());
  }

  @Test
  void aMissingAssignmentIsDifferentFromAConflict() {
    var other = addPost(2);
    assertThrows(
        GroupRepository.PostNotFoundRuntimeException.class,
        () -> groups.changeUnofficialPostNames(group.id(), user, List.of(rename(other, ""))));
    assertEquals(group.version(), reload().version());
  }

  @Test
  void renamingInAMissingGroupFails() {
    assertThrows(
        GroupRepository.GroupNotFoundException.class,
        () ->
            groups.changeUnofficialPostNames(GroupId.generate(), user, List.of(rename(post, ""))));
  }

  @Test
  void aRefusedImageChangeRollsBackTheVersion() {
    assertThrows(
        SecurityException.class,
        () ->
            groups.setBannerUri(
                group.id(),
                Optional.of(new ImageUri("banner.png")),
                locked -> {
                  assertEquals(group.id(), locked.id());
                  throw new SecurityException();
                }));
    assertEquals(group, reload());
  }

  @Test
  void replacingAnImageReportsItsPreviousValueAndRetainsOtherImages() throws Exception {
    var avatar = Optional.of(new ImageUri("avatar.png"));
    var banner = Optional.of(new ImageUri("banner.png"));
    admin = false;
    groups.setAvatarUri(group.id(), avatar, g -> {});
    groups.setBannerUri(group.id(), banner, g -> {});
    var result = groups.setAvatarUri(group.id(), Optional.empty(), g -> {});
    assertEquals(avatar, result.replaced());
    assertEquals(banner, reload().bannerUri());
    assertEquals(result.groupVersion(), reload().version());
    admin = true;
    assertEquals(2, reload().groupMembers().size());
  }

  @Test
  void postChangesRejectStaleCopies() {
    posts.save(post.withOrder(new Order(4)));
    assertThrows(StaleDomainObjectException.class, () -> posts.save(post));
    assertEquals(4, posts.get(post.id()).orElseThrow().order().value());
  }

  @Test
  void deletingAnUnusedPostAlsoRemovesItsTranslation() throws Exception {
    var unused = addPost(2);
    int before = db.queryForObject("SELECT count(*) FROM g_text", Integer.class);
    posts.delete(unused.id());
    assertEquals(before - 1, db.queryForObject("SELECT count(*) FROM g_text", Integer.class));
    assertThrows(StaleDomainObjectException.class, () -> posts.save(unused));
  }

  @Test
  void aUsedPostCannotBeDeleted() {
    assertThrows(PostRepository.PostIsUsedException.class, () -> posts.delete(post.id()));
    assertEquals(2, reload().groupMembers().size());
  }

  @Test
  void reorderingRollsBackWhenTheLastPostIsStale() {
    var other = addPost(2);
    var sorted = new ArrayList<>(List.of(post, other));
    sorted.sort(Comparator.comparing(p -> p.id().value()));
    posts.save(sorted.getLast());
    assertThrows(StaleDomainObjectException.class, () -> posts.saveAll(sorted.reversed()));
    assertEquals(sorted.getFirst(), posts.get(sorted.getFirst().id()).orElseThrow());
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
    var current = users.get(user).orElseThrow();
    users.delete(user);
    assertThrows(StaleDomainObjectException.class, () -> users.save(current));
    assertTrue(users.get(user).isEmpty());
  }

  @Test
  void publicAndAdministrativeQueriesObserveDifferentVisibilityAndFieldSets() {
    var profiles = new JdbcProfileQueries(db, context.getBean(ProfileVisibility.class));
    var directory = new JdbcDirectoryQueries(db);
    admin = false;
    assertEquals(directory.person(user.value(), false), profiles.publicProfile(user));
    assertTrue(profiles.publicProfile(hidden).isEmpty());
    assertTrue(profiles.administrativeProfile(hidden).isEmpty());
    assertTrue(profiles.publicProfile(UserId.generate()).isEmpty());
    admin = true;
    assertEquals(directory.person(hidden.value(), true), profiles.publicProfile(hidden));
    var account = profiles.administrativeProfile(hidden).orElseThrow();
    assertEquals("bruno@example.org", account.email());
    assertTrue(account.locked());
    assertEquals("EN", account.language());
    assertTrue(profiles.administrativeProfile(UserId.generate()).isEmpty());
  }

  @Test
  void directoryAndRosterShareTheCurrentAvatarVersionWithoutPrivateProfileData() {
    users.setLocked(hidden, false);
    var avatar = new ImageUri("bruno.jpg");
    users.save(users.get(hidden).orElseThrow().withAvatarUri(avatar));
    admin = false;
    var profile = users.get(hidden).orElseThrow();
    assertNull(profile.extended());
    assertEquals(avatar.version(), profile.avatarVersion());
    var teammate =
        new JdbcDirectoryQueries(db)
            .group(group.id().value(), false).orElseThrow().members().stream()
                .map(row -> row.user())
                .filter(member -> member.id().equals(hidden.value()))
                .findFirst()
                .orElseThrow();
    assertEquals(new PublicProfile(profile), teammate);

    admin = true;
    users.save(users.get(hidden).orElseThrow().withAvatarUri(null));
    admin = false;
    assertEquals(
        ImageUri.defaultUserAvatar().version(), users.get(hidden).orElseThrow().avatarVersion());
  }

  @Test
  void aProfileEditCannotOverwriteANewerAvatar() {
    var current = users.get(user).orElseThrow();
    var avatar = new ImageUri("alice.jpg");
    users.save(current.withAvatarUri(avatar));
    assertThrows(StaleDomainObjectException.class, () -> users.save(current));
    assertEquals(avatar, users.get(user).orElseThrow().extended().avatarUri());
  }

  @Test
  void aPasswordlessAccountNeverMatchesAPassword() {
    assertFalse(users.checkPassword(user, "testing a password"));
  }

  @Test
  void aRecoveryTokenMustFollowSessionRevocation() throws Exception {
    db.update(
        "UPDATE g_user SET sessions_revoked_at=now()+interval '1 minute' WHERE user_id=?",
        user.value());
    var token = resets.createAdminRecoveryToken(user).token();
    assertEquals(Optional.of(user), resets.getUserOfValidAdminRecoveryToken(token));
    assertTrue(resets.getUserOfValidToken(token).isEmpty());
    assertEquals(user, resets.useAdminRecoveryToken(token));
    assertThrows(
        PasswordResetRepository.TokenNotFoundRuntimeException.class,
        () -> resets.useAdminRecoveryToken(token));
  }

  @Test
  void revokingSessionsWithdrawsTheQueuedResetLinkItInvalidates() {
    cancelled.clear();

    users.revokeSessions(user);

    assertEquals(List.of(new Challenge(Flow.PASSWORD_RESET, user.value().toString())), cancelled);
  }

  @Test
  void lockingDeletingOrRewritingTheEmailOfAnAccountWithdrawsTheQueuedLinksItInvalidates() {
    var reset = new Challenge(Flow.PASSWORD_RESET, user.value().toString());
    var emailChange = new Challenge(Flow.EMAIL_CHANGE, user.value().toString());

    cancelled.clear();
    users.setLocked(user, true);
    assertEquals(List.of(reset), cancelled);

    cancelled.clear();
    users.setLocked(user, false);
    var current = users.get(user).orElseThrow();
    users.save(current);
    assertEquals(List.of(), cancelled);

    current = users.get(user).orElseThrow();
    users.save(
        current.correctRegistration(current.acceptanceYear(), new Email("Alice@example.org")));
    assertEquals(List.of(reset, emailChange), cancelled);

    cancelled.clear();
    users.delete(user);
    assertEquals(List.of(reset, emailChange), cancelled);
  }

  @Test
  void removingAnActivationOrAPendingEmailChangeWithdrawsItsQueuedLink() {
    var activations = context.getBean(UserActivationRepository.class);
    var emailChanges = context.getBean(EmailChangeRepository.class);
    db.update(
        "INSERT INTO g_allow_list(cid,created_at) VALUES('newbie',now()) ON CONFLICT DO NOTHING");
    var activation = activations.createActivationToken(new Cid("newbie")).orElseThrow();
    var change = emailChanges.create(user, new Email("alice.new@example.org"));
    cancelled.clear();

    activations.removeActivation(new Cid("newbie"));
    assertFalse(activations.isTokenValid(activation));
    assertEquals(List.of(new Challenge(Flow.ACTIVATION, "newbie")), cancelled);

    cancelled.clear();
    emailChanges.delete(user);
    assertTrue(emailChanges.get(change, user).isEmpty());
    assertEquals(List.of(new Challenge(Flow.EMAIL_CHANGE, user.value().toString())), cancelled);
  }

  @Test
  void revocationInvalidatesOutstandingTokens() throws Exception {
    var token = resets.createAdminRecoveryToken(user).token();
    users.revokeSessions(user);
    assertTrue(resets.getUserOfValidAdminRecoveryToken(token).isEmpty());
    assertEquals(1, resets.removeInvalidPasswordResetTokens());
  }

  private ClientUid client(String name, UserId owner) {
    var id = ClientUid.generate();
    db.update(
        "INSERT INTO g_text(text_id,sv,en) VALUES(?,?,?)",
        id.value(),
        "Beskrivning",
        "Description");
    db.update(
        """
        INSERT INTO g_client(client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official,created_by)
        VALUES(?,?,?, ?,?,now(),?,?,?)
        """,
        id.value(),
        ClientId.generate().value(),
        "{bcrypt}$unused",
        "https://example.org/callback",
        name,
        id.value(),
        owner == null,
        owner == null ? null : owner.value());
    return id;
  }

  @Test
  void roleEditsPreserveInvisibleMembersAndSeparateAssignmentsByClientAndName() throws Exception {
    var roles = context.getBean(ClientAuthorityRepository.class);
    var client = client("Official", null);
    var other = client("Other", user);
    var staff = new AuthorityName("staff");
    var empty = new AuthorityName("empty");
    var parent = group.superGroupId();
    var position = new AuthoritySuperGroupPost(parent, post.id());
    roles.create(client, staff);
    roles.create(client, empty);
    roles.create(other, staff);
    roles.save(
        new Authority(client, staff, List.of(parent), List.of(position), List.of(user, hidden)),
        List.of());

    admin = false;
    assertEquals(Set.of(staff, empty), Set.copyOf(roles.names(client)));
    assertEquals(2, roles.getAllByClient(client).size());
    assertEquals(
        new Authority(client, empty, List.of(), List.of(), List.of()),
        roles.get(client, empty).orElseThrow());
    assertEquals(Optional.empty(), roles.get(other, empty));
    assertTrue(roles.get(other, staff).orElseThrow().users().isEmpty());
    var editable = roles.get(client, staff).orElseThrow();
    assertEquals(
        new Authority(client, staff, List.of(parent), List.of(position), List.of(user)), editable);
    roles.save(editable.reassign(List.of(), List.of(), List.of()), editable.users());
    assertTrue(roles.get(client, staff).orElseThrow().users().isEmpty());
    admin = true;
    assertEquals(
        new Authority(client, staff, List.of(), List.of(), List.of(hidden)),
        roles.get(client, staff).orElseThrow());
  }

  @Test
  void unlockingSomeoneDuringARoleEditDoesNotRemoveTheirUnseenGrant() throws Exception {
    var roles = context.getBean(ClientAuthorityRepository.class);
    var client = client("Owned", user);
    var staff = new AuthorityName("staff");
    roles.create(client, staff);
    roles.save(
        new Authority(client, staff, List.of(), List.of(), List.of(user, hidden)), List.of());
    admin = false;
    var visible = roles.get(client, staff).orElseThrow();
    assertEquals(List.of(user), visible.users());
    db.update("UPDATE g_user SET locked=false WHERE user_id=?", hidden.value());
    roles.save(visible.reassign(List.of(), List.of(), List.of()), visible.users());
    assertEquals(List.of(hidden), roles.get(client, staff).orElseThrow().users());
  }

  @Test
  void clientRestrictionsRoundTripOnlyTheirOwnGroupIdentifiers() {
    var clients = context.getBean(ClientRepository.class);
    var id = ClientUid.generate();
    var parent = group.superGroupId();
    var restrictions = new ClientRestriction(ClientRestrictionId.generate(), List.of(parent));
    clients.create(
        new Client(
            id,
            ClientId.generate(),
            new ClientSecret("{bcrypt}$unused"),
            new ClientRedirectUrl("https://example.org/callback"),
            new PrettyName("Official"),
            new Text(),
            List.of(Scope.PROFILE),
            null,
            new ClientOwnerOfficial(),
            restrictions));
    assertEquals(Optional.of(restrictions), clients.get(id).orElseThrow().restrictions());
    assertTrue(clients.getAll().getFirst().restrictions().orElseThrow().allows(Set.of(parent)));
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
    admin = false;
    var ids = Set.of(user, hidden, UserId.generate());
    assertEquals(Set.of(user), profiles.publicProfiles(ids).keySet());
    admin = true;
    assertEquals(Set.of(user, hidden), profiles.publicProfiles(ids).keySet());
  }

  @Test
  void ownershipIsScopedToTheClientAndItsOwnKey() {
    var clients = new JdbcClientOwnership(db);
    var owned = client("Mine", user);
    var official = client("Official", null);
    var key = createKey(ApiKeyType.CLIENT);
    db.update(
        "INSERT INTO g_client_api_key(client_uid,api_key_id,created_at) VALUES(?,?,now())",
        owned.value(),
        key.value());
    assertTrue(clients.ownsAny(user));
    assertFalse(clients.ownsAny(hidden));
    assertTrue(clients.owns(user, owned));
    assertFalse(clients.owns(hidden, owned));
    assertFalse(clients.owns(user, official));
    assertTrue(clients.ownsKey(user, key));
    assertFalse(clients.ownsKey(hidden, key));
    assertFalse(clients.ownsKey(user, ApiKeyId.generate()));
    var linked = context.getBean(ClientRepository.class);
    var credential = keys.getById(key).orElseThrow();
    assertEquals(owned, linked.getByApiKey(credential).orElseThrow().clientUid());
    keys.setNewGeneratedToken(key, new ApiKeyToken("{bcrypt}$rotated"));
    assertTrue(linked.getByApiKey(credential).isEmpty());
    assertEquals(
        owned, linked.getByApiKey(keys.getById(key).orElseThrow()).orElseThrow().clientUid());
  }

  @Test
  void approvalListsRespectTheClientAndOnlyAdministratorsCanIncludeLockedAccounts() {
    var people = new JdbcApprovedPeople(db);
    var grants = new ClientApprovalsRepositoryAdapter(db);
    var app = client("App", user);
    var other = client("Another", null);
    grants.addClientApproval(user, app);
    grants.addClientApproval(hidden, app);
    assertEquals(
        List.of(user.value()),
        people.forClient(app, false).stream().map(PublicProfile::id).toList());
    assertEquals(2, people.forClient(app, true).size());
    assertTrue(people.forClient(other, true).isEmpty());
    grants.deleteUserApproval(app, user);
    assertTrue(people.forClient(app, false).isEmpty());
  }

  @Test
  void consentAndDeletionReadOnlyTheUsersGrantsAndUnresolvedContacts() {
    var grants = new ClientApprovalsRepositoryAdapter(db);
    var summaries = new JdbcApprovedClients(db);
    var clients = new JdbcDeletionClients(db, context.getBean(ProfileVisibility.class));
    var shared = client("Shared", hidden);
    var official = client("Official", null);
    var unrelated = client("Unrelated", null);
    grants.addClientApproval(user, shared);
    grants.addClientApproval(user, official);
    grants.addClientApproval(hidden, unrelated);
    grants.rememberWithdrawnContact(user, official);
    grants.rememberWithdrawnContact(user, unrelated);
    assertTrue(summaries.withdrawn(user).isEmpty());
    assertEquals(
        List.of("Official", "Shared"),
        summaries.current(user).stream().map(ApprovedClients.Summary::name).sorted().toList());
    var approved = new DeletionClients.Official(official, new PrettyName("Official"));
    assertEquals(List.of(approved), clients.officialApprovals(user));
    assertEquals(Optional.of(approved), clients.officialApproval(user, official));
    assertTrue(clients.officialApproval(user, shared).isEmpty());
    assertTrue(clients.officialApproval(user, unrelated).isEmpty());
    assertEquals(List.of("Shared"), clients.ownedBy(hidden));
    assertTrue(clients.ownedBy(user).isEmpty());
    grants.rememberWithdrawnContact(user, shared);
    grants.rememberWithdrawnContact(user, shared);
    assertEquals(2, clients.sharedWith(user).size());
    grants.deleteUserApproval(shared, user);
    assertEquals(
        List.of(new ApprovedClients.Summary(shared.value(), "Shared", "Description")),
        summaries.withdrawn(user));
    assertEquals(1, summaries.current(user).size());
    var owner =
        clients.sharedWith(user).stream()
            .flatMap(c -> c.owner().stream())
            .findFirst()
            .orElseThrow();
    assertEquals("Test 'bruno' Person", owner.name());
    admin = false;
    var contact =
        clients.sharedWith(user).stream()
            .flatMap(c -> c.owner().stream())
            .findFirst()
            .orElseThrow();
    assertNull(contact.firstName());
    assertEquals("bruno@example.org", contact.name());
    grants.dismissWithdrawnContact(user, shared);
    assertEquals(
        List.of(new DeletionClients.Shared("Official", Optional.empty())),
        clients.sharedWith(user));
  }

  private ApiKeyId createKey(ApiKeyType kind) {
    var id = ApiKeyId.generate();
    keys.create(
        new ApiKey(
            id, new PrettyName("Directory"), new Text(), kind, new ApiKeyToken("{bcrypt}$test")));
    return id;
  }

  @Test
  void infoDirectoryKeepsEmptyTypesAndOnlyShowsPermittedPublicMemberships() throws Exception {
    var info = new JdbcInfoQueries(db);
    db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES(?,now())",
        "spare");
    var key = createKey(ApiKeyType.INFO);
    settings.createEmptyInfoSettings(key);
    assertTrue(info.forInfoKey(key).isEmpty());
    settings.setInfoSettings(key, new ApiKeyInfoSettings(0, List.of(type)));
    posts.save(
        new Post(post.id(), post.version(), post.name(), new EmailPrefix("board"), post.order()));
    groups.setBannerUri(group.id(), Optional.of(new ImageUri("board.png")), g -> {});
    var types = info.forInfoKey(key);
    assertEquals(1, types.size());
    var roster = types.getFirst().superGroups().getFirst();
    assertEquals(group.superGroupId().value(), roster.superGroup().id());
    assertTrue(roster.hasBanner());
    assertFalse(roster.hasAvatar());
    assertEquals(1, roster.members().size());
    assertEquals(user.value(), roster.members().getFirst().user().id());
    assertEquals("board", roster.members().getFirst().post().emailPrefix());
    var all = info.forAdmin();
    assertEquals(2, all.size());
    assertTrue(all.stream().anyMatch(t -> t.type().equals("spare") && t.superGroups().isEmpty()));
    assertEquals(
        2,
        all.stream()
            .flatMap(t -> t.superGroups().stream())
            .findFirst()
            .orElseThrow()
            .members()
            .size());
    keys.delete(key);
    assertTrue(info.forInfoKey(key).isEmpty());
  }

  @Test
  void deletingAKeyCleansUpItsTypeReferences() throws Exception {
    var id = createKey(ApiKeyType.INFO);
    settings.createEmptyInfoSettings(id);
    settings.setInfoSettings(id, new ApiKeyInfoSettings(0, List.of(type)));
    assertEquals(List.of(type), settings.getInfoSettings(id).superGroupTypes());
    keys.delete(id);
    assertTrue(keys.getById(id).isEmpty());
    assertEquals(
        0, db.queryForObject("SELECT count(*) FROM g_api_key_to_super_group_type", Integer.class));
    assertThrows(
        StaleDomainObjectException.class,
        () -> settings.setInfoSettings(id, new ApiKeyInfoSettings(1, List.of())));
  }

  @Test
  void accountSyncIncludesOnlyAuthorizedTypesAndKeepsEmptyTerms() throws Exception {
    var query = new JdbcAccountScaffold(db);
    var key = createKey(ApiKeyType.ACCOUNT_SCAFFOLD);
    settings.createEmptyAccountScaffoldSettings(key);
    assertTrue(query.superGroups(key).isEmpty());
    assertTrue(query.managedUsers(key).isEmpty());
    var managed = new ApiKeyAccountScaffoldSettings.Row(type, true);
    settings.setAccountScaffoldSettings(
        key, new ApiKeyAccountScaffoldSettings(0, List.of(managed)));

    var parent = query.superGroups(key).getFirst();
    assertTrue(parent.useManagedAccount());
    assertEquals("digit", parent.name());
    assertEquals("digit-25", parent.groups().getFirst().name());
    assertTrue(parent.groups().getFirst().members().isEmpty());
    assertTrue(query.managedUsers(key).isEmpty());

    db.update("INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now())", hidden.value());
    groups.save(
        group.withGroupMembers(
            List.of(member(hidden, post), member(hidden, addPost(2)), member(user, post))));
    var assignments = query.superGroups(key).getFirst().groups().getFirst().members();
    assertEquals(2, assignments.size());
    assertEquals(post.id().value(), assignments.getFirst().post().postId());
    assertEquals("bruno@example.org", assignments.getFirst().user().email());
    assertEquals(List.of(assignments.getFirst().user()), query.managedUsers(key));

    var unmanaged = new ApiKeyAccountScaffoldSettings.Row(type, false);
    settings.setAccountScaffoldSettings(
        key, new ApiKeyAccountScaffoldSettings(1, List.of(unmanaged)));
    assertTrue(query.managedUsers(key).isEmpty());
    var full = query.superGroups(key).getFirst();
    assertFalse(full.useManagedAccount());
    assertEquals(3, full.groups().getFirst().members().size());

    keys.delete(key);
    assertTrue(query.superGroups(key).isEmpty());
    assertTrue(query.managedUsers(key).isEmpty());
  }

  @Test
  void infoKeyNeverGrantsAccessToAccountSync() {
    var query = new JdbcAccountScaffold(db);
    var key = createKey(ApiKeyType.INFO);
    settings.createEmptyInfoSettings(key);
    settings.setInfoSettings(key, new ApiKeyInfoSettings(0, List.of(type)));
    assertTrue(query.superGroups(key).isEmpty());
    assertTrue(query.managedUsers(key).isEmpty());
  }

  @Test
  void omittingAManagedTypeRemovesItsFlagAndReAddingItStartsUnmanaged() {
    var id = createKey(ApiKeyType.ACCOUNT_SCAFFOLD);
    settings.createEmptyAccountScaffoldSettings(id);
    var row = new ApiKeyAccountScaffoldSettings.Row(type, true);
    settings.setAccountScaffoldSettings(id, new ApiKeyAccountScaffoldSettings(0, List.of(row)));
    settings.setAccountScaffoldSettings(id, new ApiKeyAccountScaffoldSettings(1, List.of()));
    assertEquals(
        0,
        db.queryForObject(
            "SELECT count(*) FROM g_api_key_account_scaffold_requires_managed", Integer.class));
    var unmanaged = new ApiKeyAccountScaffoldSettings.Row(type, false);
    settings.setAccountScaffoldSettings(
        id, new ApiKeyAccountScaffoldSettings(2, List.of(unmanaged)));
    assertEquals(List.of(unmanaged), settings.getAccountScaffoldSettings(id).superGroupTypes());
  }

  @Test
  void aDeletedScaffoldKeyCannotBeEdited() throws Exception {
    var id = createKey(ApiKeyType.ACCOUNT_SCAFFOLD);
    settings.createEmptyAccountScaffoldSettings(id);
    var row = new ApiKeyAccountScaffoldSettings.Row(type, true);
    settings.setAccountScaffoldSettings(id, new ApiKeyAccountScaffoldSettings(0, List.of(row)));
    var before = settings.getAccountScaffoldSettings(id);
    assertEquals(List.of(row), before.superGroupTypes());
    keys.delete(id);
    assertThrows(
        StaleDomainObjectException.class, () -> settings.setAccountScaffoldSettings(id, before));
  }
}
