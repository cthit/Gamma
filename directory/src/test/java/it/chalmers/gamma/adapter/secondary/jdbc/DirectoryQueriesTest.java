package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcGroupQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.group.JdbcGroupImages;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.image.GroupImageQueries.Images;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.supergroup.AlumniLinks;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class DirectoryQueriesTest extends DirectoryFixture {
  @Test
  void publicProjectionsExcludeLockedPeopleButRetainTheirVisibleTeammates() {
    var queries = new JdbcDirectoryQueries(db);
    assertTrue(queries.person(hidden.value(), DirectoryVisibility.PUBLIC).isEmpty());
    assertTrue(queries.history(hidden.value(), DirectoryVisibility.PUBLIC).isEmpty());
    var alice = queries.person(user.value(), DirectoryVisibility.PUBLIC).orElseThrow();
    assertEquals(List.of(alice), queries.people(DirectoryVisibility.PUBLIC));
    var current = queries.current(DirectoryVisibility.PUBLIC).getFirst();
    assertEquals(List.of(alice), current.members().stream().map(m -> m.user()).toList());
    assertEquals(
        current, queries.group(group.id().value(), DirectoryVisibility.PUBLIC).orElseThrow());
    assertEquals(
        2,
        queries
            .group(group.id().value(), DirectoryVisibility.ADMINISTRATOR)
            .orElseThrow()
            .members()
            .size());
    assertTrue(queries.group(UUID.randomUUID(), DirectoryVisibility.ADMINISTRATOR).isEmpty());
    assertEquals(List.of(current), queries.history(user.value(), DirectoryVisibility.PUBLIC));
    assertEquals(
        List.of(current),
        queries.yearbook(group.superGroupId().value(), DirectoryVisibility.PUBLIC));
    assertEquals(List.of(current), queries.holders(post.id().value(), DirectoryVisibility.PUBLIC));
    assertEquals(
        2,
        queries
            .history(hidden.value(), DirectoryVisibility.ADMINISTRATOR)
            .getFirst()
            .members()
            .size());
    var publicIndex = withinQueries(5, () -> queries.search(DirectoryVisibility.PUBLIC));
    assertEquals(List.of(alice), publicIndex.people());
    assertEquals(1, publicIndex.groups().getFirst().members().size());
    assertEquals(user.value(), publicIndex.groups().getFirst().members().getFirst().userId());
    assertNull(publicIndex.posts().getFirst().emailPrefix());
    var adminIndex = withinQueries(5, () -> queries.search(DirectoryVisibility.ADMINISTRATOR));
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
    insertUser(former, "charlie", false);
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
    var publicHistory = queries.yearbook(owner.value(), DirectoryVisibility.PUBLIC);
    assertEquals(2, publicHistory.size());
    assertTrue(publicHistory.stream().allMatch(term -> term.members().size() == 1));
    assertTrue(
        queries.yearbook(owner.value(), DirectoryVisibility.ADMINISTRATOR).stream()
            .allMatch(term -> term.members().size() == 2));
    var archive = queries.yearbook(id.value(), DirectoryVisibility.PUBLIC);
    assertEquals(1, archive.size());
    assertTrue(publicHistory.contains(archive.getFirst()));
    assertEquals(archive, queries.history(former.value(), DirectoryVisibility.PUBLIC));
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
      var linking =
          pool.submit(() ->
              parents.save(
                  new SuperGroup(
                      alumni,
                      entry.alumni().version() + 1,
                      new Name("didit"),
                      new PrettyName("didIT"),
                      new SuperGroupType("alumni"),
                      new Text(),
                      Optional.of(current.id()))));
      assertThrows(TimeoutException.class, () -> linking.get(500, TimeUnit.MILLISECONDS));
      assertEquals(
          1,
          db.queryForList(
                  "SELECT 1 FROM g_super_group WHERE super_group_id=? FOR NO KEY UPDATE NOWAIT",
                  Integer.class,
                  alumni.value())
              .size(),
          "A writer waiting for the current group must not hold the alumni group");
      release.countDown();
      assertEquals(true, edit.get(10, TimeUnit.SECONDS));
      var refused =
          assertThrows(ExecutionException.class, () -> approval.get(10, TimeUnit.SECONDS));
      assertInstanceOf(StaleDomainObjectException.class, refused.getCause());
      var stale = assertThrows(ExecutionException.class, () -> linking.get(10, TimeUnit.SECONDS));
      assertInstanceOf(StaleDomainObjectException.class, stale.getCause());
    }
    assertTrue(parents.get(alumni).orElseThrow().alumniOf().isEmpty());
  }

  @Test
  void twoAlumniGroupsCanExchangeTheirCurrentGroupsAtTheSameTime() throws Exception {
    db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES('alumni',now())");
    var first = group.superGroupId();
    var second = SuperGroupId.generate();
    parents.save(
        new SuperGroup(second, 0, new Name("styrit"), new PrettyName("styrIT"), type, new Text()));
    var former = alumniOf(first, "didit");
    var retired = alumniOf(second, "dstyrit");
    var held = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var transaction = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var reader =
          pool.submit(() ->
              transaction.execute(status -> {
                db.queryForList(
                    "SELECT 1 FROM g_super_group WHERE super_group_id=? FOR NO KEY UPDATE",
                    Integer.class,
                    former.id().value());
                held.countDown();
                try {
                  return release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                  throw new IllegalStateException(interrupted);
                }
              }));
      assertTrue(held.await(5, TimeUnit.SECONDS));
      var one = pool.submit(() -> parents.save(moved(former, second)));
      assertThrows(TimeoutException.class, () -> one.get(500, TimeUnit.MILLISECONDS));
      var other = pool.submit(() -> parents.save(moved(retired, first)));
      assertThrows(TimeoutException.class, () -> other.get(500, TimeUnit.MILLISECONDS));
      release.countDown();
      assertEquals(true, reader.get(10, TimeUnit.SECONDS));
      one.get(10, TimeUnit.SECONDS);
      other.get(10, TimeUnit.SECONDS);
    }
    assertEquals(Optional.of(second), parents.get(former.id()).orElseThrow().alumniOf());
    assertEquals(Optional.of(first), parents.get(retired.id()).orElseThrow().alumniOf());
  }

  private SuperGroup alumniOf(SuperGroupId current, String name) {
    var id = SuperGroupId.generate();
    parents.save(
        new SuperGroup(
            id,
            0,
            new Name(name),
            new PrettyName(name),
            new SuperGroupType("alumni"),
            new Text(),
            Optional.of(current)));
    return parents.get(id).orElseThrow();
  }

  private static SuperGroup moved(SuperGroup alumni, SuperGroupId current) {
    return new SuperGroup(
        alumni.id(),
        alumni.version(),
        alumni.name(),
        alumni.prettyName(),
        alumni.type(),
        alumni.description(),
        Optional.of(current));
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
    assertEquals(
        group.id().value(), queries.current(DirectoryVisibility.PUBLIC).getFirst().group().id());
    db.update("UPDATE g_group SET year_start=2100 WHERE e_name='digit-older'");
    assertTrue(queries.current(DirectoryVisibility.PUBLIC).getFirst().members().isEmpty());
    assertEquals(
        2, queries.yearbook(group.superGroupId().value(), DirectoryVisibility.PUBLIC).size());
    assertEquals(1, queries.history(user.value(), DirectoryVisibility.PUBLIC).size());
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
            new JdbcDirectoryQueries(db)
                .group(group.id().value(), DirectoryVisibility.PUBLIC)
                .orElseThrow()
                .group()),
        catalog.groups());
    var terms = catalog.terms(group.superGroupId());
    assertEquals(1, terms.size());
    assertEquals(group.prettyName().value(), terms.getFirst().prettyName());
    assertEquals(group.years(), terms.getFirst().years());
    assertTrue(catalog.terms(SuperGroupId.generate()).isEmpty());
  }
}
